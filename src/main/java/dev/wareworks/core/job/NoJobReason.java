package dev.wareworks.core.job;

/**
 * Why {@link JobPlanner#plan} created no job (or what it skipped before finding one), for goggles and back-off
 * ({@code docs/warehouse-system.md} §7.1). Declared in priority order: the first reason present is the most relevant
 * one to show. {@link #name()} is a stable name.
 */
public enum NoJobReason {
    /**
     * A filled container an input station or a collecting port holds is <b>awaited as an item</b> (ADR-089 amendment):
     * a production order, a request or a stock keeper minimum waits for it, so a fluid bay, which would drain it, is not
     * offered it, and no other storage location takes it now. The cure is room on a shelf; once nothing waits any more
     * the container is poured as usual. Declared first because it names what a player cannot guess from a bay with room
     * standing beside the input. Arms the back-off like {@link #WAREHOUSE_FULL}: it is reached after the same walk.
     */
    AWAITED_AS_ITEM,
    /**
     * An input station holds items and the storage locations that may take them have no room (back off
     * {@code fullBackoffTicks}). More space or a retrieval relieves it.
     */
    WAREHOUSE_FULL,
    /**
     * An input station holds items that <b>no</b> storage location's filter accepts (M8, ADR-021). Told apart from
     * {@link #WAREHOUSE_FULL} because the cure is different: a retrieval frees space but never makes a filter match,
     * so the player needs an unfiltered location, not a bigger warehouse.
     */
    NO_MATCHING_FILTER,
    /**
     * An input station holds items that would fit a storage location's filter, and every such location takes one item
     * type at a time and holds, or awaits, another one (issue #53, {@code docs/warehouse-system.md} §7): a wall of rack
     * bays whose every bay is already some other item's. Told apart from {@link #NO_MATCHING_FILTER} because no filter is
     * at fault, so another filter would not help: the cure is a free bay, or a chest behind a Warehouse Interface for the
     * long tail of item types. Wins over {@link #NO_MATCHING_FILTER} when both applied, because a free place of the
     * right kind is what was missing. Arms the back-off like {@link #NO_MATCHING_FILTER}: it is reached after the same
     * candidate walk.
     */
    NO_LOCATION_FOR_TYPE,
    /**
     * Package mode (issue #40, owner decision E3, review fix 2026-11-22): an input station holds a box, and the only
     * storage locations with room for it were <b>empty rack bays without a Create Package Filter</b>, which package
     * mode keeps boxes out of (a bay holds one item key and every box is its own key). Told apart from
     * {@link #WAREHOUSE_FULL} because the cure is a Package Filter in a bay's filter slot, or a chest behind an
     * interface, not more room. Never reported with package mode off. Arms the back-off like {@link #WAREHOUSE_FULL}:
     * it is reached after the same candidate walk.
     */
    PACKAGE_BAY_NEEDS_FILTER,
    /**
     * An accepting warehouse port was the only target left for an input station's items and it accepts nothing right
     * now (M17, issue #12): the port's buffer is full, so the input backs up exactly as it does when a warehouse is
     * full — nothing is destroyed and nothing is dropped.
     * <p>
     * Reported <b>instead of</b> {@link #AT_MAXIMUM} when both applied, with M15's own argument turned around: a
     * maximum is not a fault, but an overflow that cannot get rid of its items is the thing to go and fix, so it is the
     * more specific and the more actionable answer. It loses to {@link #WAREHOUSE_FULL}, because a storage location
     * that was ranked and gave nothing is a genuinely full warehouse again.
     * <p>
     * Unlike {@link #AT_MAXIMUM} it <b>does</b> arm the dispatcher's {@code fullBackoffTicks} back-off: reaching it
     * costs a full candidate walk, an estimate and a live simulation per candidate, which is exactly the work
     * {@link #WAREHOUSE_FULL} and {@link #NO_MATCHING_FILTER} back off to protect.
     */
    PORT_FULL,
    /**
     * An input station holds items a stock rule will not let the warehouse store any more: its maximum is reached
     * (M15, issue #3). Told apart from {@link #WAREHOUSE_FULL} and {@link #NO_MATCHING_FILTER} because it is not a
     * fault at all — the input backs up <b>on purpose</b>, and neither a bigger warehouse nor another filter changes
     * it; only taking items out, raising the maximum or removing the rule does. Reported instead of a filter mismatch
     * when both applied, because it is the more specific and the more actionable answer.
     * <p>
     * It is also the one skip reason that must <b>not</b> arm the dispatcher's {@code fullBackoffTicks} back-off: a
     * maximum is answered by a single lookup before any candidate, estimate or live call, so there is no expensive
     * scan to protect, and holding storing back for every other input of the aisle because one item is capped would
     * be a real fault caused by a working rule.
     */
    AT_MAXIMUM,
    /** An open request's output station accepts nothing. */
    OUTPUT_FULL,
    /**
     * A production order's station accepts nothing, so its ingredients cannot be delivered right now (M11, ADR-024).
     * Told apart from {@link #OUTPUT_FULL} because the cure is different: the player's machine has to take what is
     * already in the station's buffer, rather than a funnel having to drain an output.
     */
    PRODUCTION_FULL,
    /** An open request's item is not in stock (or all of it is reserved, or the live inventories disagree). */
    NOT_IN_STOCK,
    /**
     * An open <b>fill</b> request's fluid is in a bay, and no empty container to fill it into is in stock (M31, issue
     * #21, ADR-073): the more specific half of {@link #NOT_IN_STOCK}, which is why it is declared right after it. The
     * cure is an empty container — a bucket put into an input, or one a production pattern makes — or the pipe at the
     * back of the bay, which needs none.
     * <p>
     * Like {@link #AT_MAXIMUM} it must <b>not</b> arm the dispatcher's {@code fullBackoffTicks} back-off: it is answered
     * by index lookups before any live call, and backing off would stop storing from every input station of the aisle
     * because one request lacks a bucket — which is exactly the request a bucket arriving at an input would cure.
     */
    NO_EMPTY_CONTAINERS,
    /**
     * A fluid line on the tank route waits because <b>no crane with a fluid tank</b> can serve it (issue #70, ADR-093):
     * the line was given the tank route when it was created and never falls back to buckets. The cure is a crane tank
     * fitted again, or a tank crane that reaches the station and a bay. Like {@link #NO_EMPTY_CONTAINERS} it must not
     * arm the back-off: it is answered by one question before any candidate or live call.
     */
    NO_TANK_CRANE,
    /**
     * A fluid line on the tank route waits because <b>both tank compartments</b> of its production station hold, or
     * expect, other fluids (issue #70, ADR-093): a crane must never arrive with a third fluid. The cure is the player's
     * machine pumping one compartment empty. Like {@link #NO_EMPTY_CONTAINERS} it must not arm the back-off.
     */
    STATION_TANK_BOUND,
    /** An open request's output station is unavailable (not loaded or gone). */
    LOCATION_UNAVAILABLE,
    /**
     * The warehouse has racks that could have served this run, and the crane cannot <b>drive</b> to them: a rail was
     * broken or closed, so a part of the network no longer joins the aisle the machine stands on (M21, ADR-033).
     * <p>
     * Reported by the controller rather than by the planner, which never learns about rails at all: a rack with no
     * route is dropped by {@link PlannerInput#available()} exactly like one in an unloaded chunk, so the planner's own
     * answer would be a true statement about the racks that were left — "not in stock", "no matching filter" — and
     * useless to the player whose rails are broken. It is declared here, below the answers that are about a specific
     * station and above {@link #BUDGET_EXHAUSTED}, because it is about the warehouse as a whole.
     * <p>
     * It arms <b>no</b> back-off, with {@link #AT_MAXIMUM}'s argument: reachability is a walk over at most 26 aisles
     * before any candidate is ranked, so there is no expensive scan to protect — and the cure is one rail, which a
     * player may place at any moment.
     */
    UNREACHABLE,
    /** The planner ran out of live simulations for this run; the next run continues. */
    BUDGET_EXHAUSTED,
    /**
     * A <b>collecting</b> warehouse port was the only arrival with anything at all, and the machine behind it hands out
     * nothing the port may fetch right now (M18, issue #13): its filter names none of what is in there, or the inventory
     * refuses to hand it out through the face the port reads.
     * <p>
     * Declared this late on purpose. It is the least alarming and the least actionable of all the reasons — a machine
     * that has nothing ready is the normal resting state of a production loop — so every honest answer of the same run,
     * from a full warehouse down to a request that waits, must win the one line the goggles show.
     * <p>
     * Like {@link #AT_MAXIMUM} it must <b>not</b> arm the dispatcher's {@code fullBackoffTicks} back-off, and for the
     * same reason: reaching it costs one map lookup per item type plus at most one live extract per type, never the
     * candidate walk with an estimate and a live simulation per candidate that the back-off exists to protect. Backing
     * off here would suspend storing from every input station of the aisle because one machine is empty — which is what
     * a collecting port's machine is most of the time.
     */
    COLLECT_SOURCE_EMPTY,
    /** No open request needs a job and no input station holds items. */
    NO_WORK;

    /**
     * Whether this reason is one a <b>collecting</b> port's own goggles may show as "the warehouse did not take these
     * items" (M18, issue #13): the answers a collect plan really produces about the warehouse, and none of the ones
     * that are about a request, an output or an accepting port.
     * <p>
     * {@link #COLLECT_SOURCE_EMPTY} is deliberately not one of them: it says the machine has nothing ready, which the
     * port's own "Ready: 0" already says better.
     */
    public boolean refusesCollecting() {
        return this == AWAITED_AS_ITEM || this == WAREHOUSE_FULL || this == NO_MATCHING_FILTER
                || this == NO_LOCATION_FOR_TYPE || this == AT_MAXIMUM;
    }

    /**
     * Whether this reason is an answer about the items an <b>input station</b> holds (issue #53): one of the reasons a
     * store plan gives when an input's items fit nowhere, which that input's own goggles may show as why its items
     * wait. Every other reason is about a request, an output, a machine or the run as a whole.
     */
    public boolean refusesStoring() {
        return this == AWAITED_AS_ITEM || this == WAREHOUSE_FULL || this == NO_MATCHING_FILTER
                || this == NO_LOCATION_FOR_TYPE || this == PACKAGE_BAY_NEEDS_FILTER || this == PORT_FULL
                || this == AT_MAXIMUM;
    }
}
