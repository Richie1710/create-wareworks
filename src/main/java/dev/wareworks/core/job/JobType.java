package dev.wareworks.core.job;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import dev.wareworks.core.warehouse.LocationKind;

/**
 * What a {@link TransportJob} does ({@code docs/warehouse-system.md} §7). {@link #name()} is the stable save name.
 * <p>
 * The kinds of the job's endpoints follow from the type: a store job picks at an input station and drops at a storage
 * location, a retrieve job picks at a storage location and drops at an output station. Leftovers in the handling head
 * can be rerouted (§8), so a job's target may later be another kind: store leftovers go back to an input buffer,
 * retrieve leftovers into a storage location.
 * <p>
 * <b>A store job may also drop at an {@link LocationKind#OUTPUT}</b> (M17, issue #12): an accepting warehouse port is a
 * target the store plan may choose and the last resort for store leftovers. The allowed target kinds are therefore a
 * <b>set</b> rather than the two named kinds — {@link #plannedTargetKind()} and {@link #fallbackTargetKind()} keep their
 * meaning for their existing readers, but they no longer enumerate everything a type may drop at.
 * <p>
 * <b>A collect job picks at an {@link LocationKind#OUTPUT}</b> (M18, issue #13): a collecting warehouse port is the one
 * output station a crane takes items <i>out of</i>, and it is never a collect job's target ({@link #COLLECT}).
 */
public enum JobType {
    /** Input station → storage location, an accepting warehouse port, or back into an input buffer. */
    STORE(LocationKind.INPUT, LocationKind.STORAGE, LocationKind.INPUT,
            Set.of(LocationKind.STORAGE, LocationKind.INPUT, LocationKind.OUTPUT)),
    /** Storage location → output station. */
    RETRIEVE(LocationKind.STORAGE, LocationKind.OUTPUT, LocationKind.STORAGE,
            Set.of(LocationKind.OUTPUT, LocationKind.STORAGE)),
    /**
     * Storage location → production station ({@code docs/warehouse-system.md} §3.5, ADR-024): one ingredient of a
     * production order on its way to the machine that will consume it.
     * <p>
     * It is a {@code RETRIEVE} in everything that matters to the warehouse — it takes items out of storage and
     * reserves them there — and differs only in where they go and in who is waiting for them. Leftovers go back into
     * storage, never to an output: nobody requested them at a station.
     */
    SUPPLY(LocationKind.STORAGE, LocationKind.PRODUCTION, LocationKind.STORAGE,
            Set.of(LocationKind.PRODUCTION, LocationKind.STORAGE)),
    /**
     * A <b>collecting</b> warehouse port → storage location, or back into an input buffer ({@code
     * docs/warehouse-system.md} §3.2.4, M18, issue #13): items the crane fetched out of the inventory a player pointed
     * the port at, on their way into the racks like anything that arrived at an input.
     * <p>
     * Its source is an {@link LocationKind#OUTPUT} — a warehouse port — and its allowed targets deliberately <b>exclude
     * {@code OUTPUT}</b>, so {@code TransportJob}'s constructor refuses a collect job that would drop at a port. That is
     * the loop answer made structural rather than a rule: collect → store → maximum → overflow → collect cannot close,
     * because a collected item can never leave through a port. It is added rather than folded into {@code STORE} for
     * exactly the reason {@code SUPPLY} was added rather than folded into {@code RETRIEVE} (ADR-024): the leftovers of
     * one must not be droppable where the leftovers of the other may go.
     */
    COLLECT(LocationKind.OUTPUT, LocationKind.STORAGE, LocationKind.INPUT,
            Set.of(LocationKind.STORAGE, LocationKind.INPUT)),
    /**
     * Storage location (empty containers) → fluid bay (fill) → the station that asked (M31, issue #21, ADR-073): one
     * <b>fill trip</b>. The crane picks empty containers from a rack, the bay fills them, and the job is retargeted to
     * the request's station inside the same transition ({@code TransportJob#filledFor}) and keeps its request.
     * <p>
     * Added as a type rather than folded into {@link #RETRIEVE}, for ADR-024's own reason: its middle stop is a fluid
     * bay, which no other job may be planned into with an empty container, and its exchange runs the other way round.
     * Its planned target is a {@link LocationKind#STORAGE} (the bay); after the fill it may drop at an
     * {@link LocationKind#OUTPUT} (the station that asked), and its leftovers go back into storage like a retrieve's —
     * never to a port. A dedicated bay outranks every shelf for a filled container, so the filled container is never put
     * down on the way: that is why the trip does not stock the filled container and fetch it again.
     * <p>
     * <b>A fluid ingredient of a production order</b> (issue #55, ADR-089) is a fill trip whose station is the
     * {@link LocationKind#PRODUCTION} station of the order and whose request id is the order's fluid <b>line</b>: the
     * filled containers drop into the station's item buffer like any ingredient and are credited to that line. Only a
     * planned fluid line ever sends a fill trip there ({@code JobPlanner#planFluidSupply}); a terminal's fill request
     * still ends at an output.
     */
    FILL(LocationKind.STORAGE, LocationKind.STORAGE, LocationKind.STORAGE,
            Set.of(LocationKind.STORAGE, LocationKind.OUTPUT, LocationKind.PRODUCTION)),
    /**
     * Fluid bay → production station in the crane's <b>fluid tank</b> (issue #70, ADR-093): one <b>pour trip</b>. The
     * crane pumps the fluid out of the bay into its tank at the pick and pours it into the station's tank compartment
     * at the drop. Its amounts are <b>millibuckets</b>, not items, and its key is the fluid line's key (the fluid's
     * filled bucket), which names the fluid and the line it serves.
     * <p>
     * Added as a type rather than folded into {@link #FILL} (ADR-093): the handling head holds nothing on a pour, so the
     * rule "held amount = what the head holds" stays true for every item job. A pour reserves no items at all
     * ({@code ReservationLedger#reservationsFor}); its fluid is booked by the pour ledger. Its leftovers go back into a
     * fluid bay ({@link LocationKind#STORAGE}), never to an output.
     */
    POUR(LocationKind.STORAGE, LocationKind.PRODUCTION, LocationKind.STORAGE,
            Set.of(LocationKind.PRODUCTION, LocationKind.STORAGE)),
    /**
     * Storage location → a <b>better</b> storage location (issue #46, ADR-079): stock a Warehouse Optimizer asked to
     * move from a low storage priority up to a higher one, one trip at a time and only while the crane has nothing else
     * to do ({@code JobPlanner}'s last stage).
     * <p>
     * Added as a type rather than planned as a {@link #RETRIEVE} into storage, for ADR-024's reason once more: it serves
     * nobody ({@link #mayCarryRequestId()} is false), it brings nothing in ({@link #bringsItemsIn()} is false, so no
     * production order is ever credited with a relocated item) and it never waits at its target. Its only allowed
     * target kind is {@link LocationKind#STORAGE}, so {@code TransportJob}'s constructor makes it impossible for a
     * relocated item to leave the warehouse through an output or a port. Before the pick it reserves stock at its
     * source <b>and</b> room at its target ({@code ReservationLedger#reservationsFor}).
     */
    RELOCATE(LocationKind.STORAGE, LocationKind.STORAGE, LocationKind.STORAGE, Set.of(LocationKind.STORAGE)),
    /**
     * Fluid intake → fluid bay in the crane's <b>fluid tank</b> (issue #77, ADR-094): one <b>collect trip</b>. The crane
     * pumps what the intake's buffer holds of the job's fluid, up to the planned ceiling, and pours it into a matching
     * fluid bay. Amounts are millibuckets; nobody asked for the fluid, so it carries no request id, and its only allowed
     * target is a {@link LocationKind#STORAGE} bay.
     */
    TANK_COLLECT(LocationKind.FLUID_INPUT, LocationKind.STORAGE, LocationKind.STORAGE, Set.of(LocationKind.STORAGE)),
    /**
     * Fluid bay → fluid output in the crane's <b>fluid tank</b> (issue #77, ADR-094): one <b>delivery trip</b>. Its
     * request id is the output's demand id, and the crane waits at an output that is full right now, like a
     * {@link #POUR} at a station. Its leftovers go back into a fluid bay.
     */
    TANK_DELIVER(LocationKind.STORAGE, LocationKind.FLUID_OUTPUT, LocationKind.STORAGE,
            Set.of(LocationKind.FLUID_OUTPUT, LocationKind.STORAGE)),
    /**
     * Fluid output → fluid bay in the crane's <b>fluid tank</b> (issue #77, ADR-094): one <b>reclaim trip</b>. Fluid an
     * output holds that is no longer its filter fluid goes back into storage. Like {@link #TANK_COLLECT} it serves nobody
     * and may only drop at a bay.
     */
    TANK_RECLAIM(LocationKind.FLUID_OUTPUT, LocationKind.STORAGE, LocationKind.STORAGE, Set.of(LocationKind.STORAGE));

    private final LocationKind sourceKind;
    private final LocationKind plannedTargetKind;
    private final LocationKind fallbackTargetKind;
    private final Set<LocationKind> allowedTargets;

    JobType(LocationKind sourceKind, LocationKind plannedTargetKind, LocationKind fallbackTargetKind,
            Set<LocationKind> allowedTargets) {
        this.sourceKind = sourceKind;
        this.plannedTargetKind = plannedTargetKind;
        this.fallbackTargetKind = fallbackTargetKind;
        this.allowedTargets = allowedTargets;
    }

    /** The kind of location the items are picked from. */
    public LocationKind sourceKind() {
        return sourceKind;
    }

    /** The kind of location a newly planned job drops at. */
    public LocationKind plannedTargetKind() {
        return plannedTargetKind;
    }

    /** The second choice for rerouted leftovers, after other locations of {@link #plannedTargetKind()} (§8). */
    public LocationKind fallbackTargetKind() {
        return fallbackTargetKind;
    }

    /**
     * Whether a job of this type takes items <b>out of storage</b>, so that before the pick it reserves stock at its
     * source instead of capacity at its target ({@code ReservationLedger#reservationsFor}). True for
     * {@link #RETRIEVE}, {@link #SUPPLY} and {@link #FILL}, whose source is the rack holding the empty containers, and
     * for {@link #RELOCATE}, which reserves room at its target as well (issue #46).
     */
    public boolean reservesSourceStock() {
        return sourceKind == LocationKind.STORAGE;
    }

    /**
     * Whether a job of this type may name who is waiting for its items ({@code TransportJob#requestId()}): a
     * {@link #RETRIEVE} names the retrieval request it serves, a {@link #SUPPLY} the ingredient line of the production
     * order it serves, a {@link #FILL} the fill request it serves (M31), a {@link #POUR} the fluid line it serves
     * (issue #70). A {@link #STORE} and a {@link #COLLECT} job never have one — nothing asked for those items, they
     * simply arrived or were fetched.
     * <p>
     * Written as the two types that <b>do</b> carry one rather than as "not a store" (M18): the list of types that serve
     * somebody is the shorter and the more stable one, and adding a type must not silently make it a request carrier.
     */
    public boolean mayCarryRequestId() {
        return this == RETRIEVE || this == SUPPLY || this == FILL || this == POUR || this == TANK_DELIVER;
    }

    /**
     * Whether a job of this type brings items <b>into</b> the warehouse: a {@link #STORE} from an input station and a
     * {@link #COLLECT} out of a machine (M18, issue #13). Such an arrival, once it really landed in storage, is what may
     * complete an open production order ({@code WarehouseControllerBlockEntity#onResultStored}, ADR-027).
     * <p>
     * A positive test rather than "not a retrieve": the store-vs-retrieve question was asked as {@code type != STORE} in
     * two places before M18, which the new type would have answered wrongly in both.
     */
    public boolean bringsItemsIn() {
        return this == STORE || this == COLLECT;
    }

    /**
     * Whether a crane with this job <b>waits</b> in front of a delivery target that accepts nothing right now, instead of
     * dropping what it can and rerouting the rest ({@code CraneExecution}, {@code ReservationLedger}).
     * <p>
     * True exactly for the types that deliver on somebody's behalf, {@link #RETRIEVE}, {@link #SUPPLY} and {@link #FILL}
     * (a filled container is waited with like a retrieve, M31), and {@link #POUR}
     * (a station compartment that is full now is waited at, issue #70), and {@link #TANK_DELIVER} (a fluid output the
     * player is still draining, issue #77): waiting is right when somebody is waiting for the items. A {@link #STORE}
     * into an accepting port must not park the crane in front of a full overflow (M17), and a {@link #COLLECT} never has
     * a delivery target at all.
     */
    public boolean waitsAtAFullTarget() {
        return this == RETRIEVE || this == SUPPLY || this == FILL || this == POUR || this == TANK_DELIVER;
    }

    /**
     * Whether a job of this type carries <b>fluid in the crane's tank</b> rather than items in the handling head, so its
     * amounts are millibuckets (issue #70, ADR-093). True for {@link #POUR} and the three tank trips of issue #77
     * ({@link #TANK_COLLECT}, {@link #TANK_DELIVER}, {@link #TANK_RECLAIM}).
     */
    public boolean carriesFluid() {
        return this == POUR || this == TANK_COLLECT || this == TANK_DELIVER || this == TANK_RECLAIM;
    }

    /**
     * Whether a job of this type may drop at a location of {@code kind}: its planned target, its reroute fallback, and
     * for a {@link #STORE} also an {@link LocationKind#OUTPUT}, i.e. an accepting warehouse port (M17, issue #12).
     */
    public boolean allowsTarget(LocationKind kind) {
        Objects.requireNonNull(kind, "kind");
        return allowedTargets.contains(kind);
    }

    /** The type with the given save name, or empty for {@code null} or unknown names. */
    public static Optional<JobType> byName(String name) {
        if (name == null)
            return Optional.empty();
        for (JobType type : values()) {
            if (type.name().equals(name))
                return Optional.of(type);
        }
        return Optional.empty();
    }
}
