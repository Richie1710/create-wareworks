package dev.wareworks.core.job;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.inventory.CapacityMath;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.inventory.LocationCount;
import dev.wareworks.core.inventory.StockView;
import dev.wareworks.core.warehouse.LocationKind;

/**
 * Plans transport jobs and reroutes ({@code docs/warehouse-system.md} §7.1, §8). Pure: it reads a
 * {@link PlannerInput}, calls its live simulation callbacks and returns a result; it reserves nothing and moves nothing.
 * <p>
 * <b>{@link #plan}</b>:
 * <ol>
 *   <li><b>RETRIEVE first</b>, for the open requests oldest first. A request's need is its remaining amount minus what
 *       its jobs already cover ({@link ReservationView#committedToRequest}); a covered request is skipped. The output
 *       must be available and accept at least 1 (live). A <b>warehouse port</b> ({@link PlannerInput#roomBound()}, M27,
 *       ADR-065) must take the whole trip, or at least one full stack of a larger one, and the trip is bounded by its
 *       live room, so the crane never waits in front of a port while the world runs. Candidates are the locations
 *       holding the key per index, available and not fully reserved, ranked by the storage priority a player gave them,
 *       <b>lowest first</b> (issue #47, ADR-078), then by travel time crane → source → output.
 *       Amount =
 *       {@code min(need, carryLimit, liveExtractable − reservedStock)}, and for a port also its room. The target's
 *       live room is measured less what other jobs already bring there ({@link ReservationView#reservedInbound}, issue
 *       #14), which is 0 for a warehouse of one crane. <b>Store filters
 *       never restrict retrieval</b> (§3.1): items already inside a location can always be fetched, even when its
 *       filter no longer accepts them. A <b>fill</b> request ({@link RequestKind#FILL}, M31, issue #21, ADR-073) is
 *       served by {@link #planFill} instead: one {@code FILL} job that picks empty containers from a rack, has a
 *       fluid bay fill them and delivers them to the request's station.</li>
 *   <li><b>SUPPLY</b> next, for the ingredients open production orders still owe their production stations
 *       ({@code docs/warehouse-system.md} §3.5, ADR-024). Planned exactly like a retrieve — same candidates, same
 *       ranking, same live validation — with the production station as the target and
 *       {@link NoJobReason#PRODUCTION_FULL} when it accepts nothing. It comes after the requests (a player waiting at
 *       a terminal is served first) and before storing, so ingredients move while new items are still arriving.</li>
 *   <li><b>ARRIVALS</b> otherwise: one round robin from the cursor over the input stations <b>and</b> the aisle's
 *       collecting warehouse ports as a single virtual list ({@link PlannerInput#inputs()} ++
 *       {@link PlannerInput#collectSources()}, M18, issue #13), so a player's request and a production order's
 *       ingredients are always planned first and collecting can never make somebody wait, while within one full walk
 *       every input and every gated-open collecting port gets its turn. A collect source is planned by
 *       {@link #planCollect}: it stores what the machine behind the port hands out, honours a stock rule's maximum and is
 *       never offered a port as its target. At most {@value #MAX_COLLECT_CANDIDATES} collect sources are examined per
 *       run.</li>
 *   <li><b>STORE</b> for an input station of that walk, skipping empty buffers. Item = the
 *       first non-empty slot. A stock rule's maximum is consulted first ({@link PlannerInput#storeHeadroom()}, M15):
 *       an item with no headroom left is skipped before any candidate work and reported as
 *       {@link NoJobReason#AT_MAXIMUM}, and a headroom smaller than the buffered amount bounds the planned amount, so
 *       the rest stays in the input on purpose. Candidates are the available storage locations whose store filter
 *       accepts the item and whose estimate exceeds their reserved capacity, ranked by (a0) a filter that
 *       <b>selects</b> the item ({@link FilterMatch#DEDICATED}; a deny list that merely does not exclude it is
 *       {@link FilterMatch#ALLOWED} and ranks like an unfiltered location), then (a) already holding the item or having
 *       room reserved for it by another job ({@link ReservationView#reservedCapacity(Object, Object)}, issue #51), then
 *       (a2) holding nothing or only items of the same type ({@link PlannerInput#itemType()}), then (a3) the storage
 *       priority a player gave the location ({@link PlannerInput#storePriority()}, higher first, M16), then (b) travel
 *       time crane → input → location. Amount =
 *       {@code min(buffered, storeHeadroom, carryLimit, liveInsertable − reservedCapacity)}, where {@code buffered}
 *       leaves out what other jobs will already pick there ({@link ReservationView#reservedBuffer}, issue #14). The
 *       aisle's <b>accepting
 *       warehouse ports</b> ({@link PlannerInput#ports()}, M17) are candidates of the same ranking, above (a0) by their
 *       target class: a <b>diversion</b> (positive {@link PlannerInput#portRank()}) outranks every location, an
 *       <b>overflow</b> (negative) loses to every location that may take the item, and their amount is bounded by the
 *       buffer and the carry limit but <b>not</b> by {@code storeHeadroom} — a stock rule's maximum is exactly what makes
 *       an overflow necessary. When an input's items fit nowhere, the reason distinguishes "no room"
 *       ({@link NoJobReason#WAREHOUSE_FULL}) from "no filter accepts them"
 *       ({@link NoJobReason#NO_MATCHING_FILTER}), from "an accepting port was the only place left and it is full"
 *       ({@link NoJobReason#PORT_FULL}) and from "a rule holds enough already"
 *       ({@link NoJobReason#AT_MAXIMUM}).</li>
 *   <li><b>RELOCATE</b> last (issue #46, ADR-079), and only when none of the stages above returned a job: the keys a
 *       Warehouse Optimizer asked to move ({@link PlannerInput#relocations()}), oldest order first. Its sources are the
 *       locations holding the key, ranked like a retrieve's ({@link #SOURCE_RANKING}, lowest priority first), its
 *       targets the storage locations that are <b>strictly better</b> for the key ({@link RelocationRule}) and may take
 *       a relocation at all ({@link PlannerInput#relocateTarget()}), ranked like a store's ({@link #RANKING}). One trip
 *       is at most the need's movable amount and the carry limit. It adds no {@link NoJobReason}, never moves the
 *       arrival cursor, and reports in {@link PlanResult#relocationsExhausted()} the needs for which nothing fits
 *       anywhere better ({@link #planRelocations}).</li>
 * </ol>
 * Candidates are tried in rank order and fall through when the live result leaves nothing (§5).
 * <p>
 * <b>Refinements</b> (recorded in {@code docs/warehouse-system.md} §7.4): a request that cannot be served now (output
 * full or unavailable, not in stock) does not block younger requests; an input whose first item fits nowhere tries its
 * other item types in slot order and then the next input, so one unstorable item never blocks every input; each run
 * makes at most {@link PlannerInput#liveSimulationBudget()} live calls; a new key prefers a storage location that is
 * empty or holds only its item type over a nearer one that holds other item types (rank (a2)), so item types are not
 * mixed while such locations are free; locations known to refuse the key right now
 * ({@link PlannerInput#insertRefused()}, {@link PlannerInput#extractRefused()}) are skipped without a live call, so a run
 * that exhausted the budget on refusals continues past them next time; a location whose store filter rejects the item
 * ({@link PlannerInput#storeFilter()}) is skipped even earlier, before the capacity estimate, so a filtered warehouse
 * spends neither live simulations nor remembered refusals on locations that could never take the item (ADR-021).
 * <p>
 * <b>{@link #planReroute}</b> follows the §8 table and never consults {@link PlannerInput#storeHeadroom()} (M15): the
 * items are already in the handling head, so they must always find a target or the crane holds for ever. Store
 * leftovers go to another storage location (same ranking as STORE, from the crane's position), else to an input
 * buffer, else to an accepting warehouse port (M17: <b>last</b>, whatever its rank, because putting items back into an
 * input is reversible and exporting them is not); retrieve leftovers go back to a storage location, else to another
 * output station (refinement: an output that did not request the items only as the last resort) and <b>never</b> to an
 * accepting port; otherwise the result is empty (the crane holds). The station fallback and the port fallback have a
 * live simulation budget of their own, so storage candidates that used up the budget never hide a station or a port that
 * accepts the items. A fluid bay kept out because its container is awaited comes after shelves and inputs and before
 * every port and output ({@link #planReroute}, ADR-089 amendment).
 * <p>
 * <b>Store filters and the retrieve reroute</b> (M8 review fix, §8): a {@code RETRIEVE} reroute puts items back that
 * already came <i>out</i> of the warehouse, so a rejecting filter is advisory there — such locations are ranked
 * <b>last</b> instead of dropped, and the location the items were just picked from can therefore always take its own
 * stock back. Every other storing path (the store plan and the store reroute) drops them, so a dedicated location never
 * receives new items its filter rejects.
 * <p>
 * <b>Storage priorities</b> (M16, issue #11, ADR-028; issue #47, ADR-078): a player's priority is a property of a
 * storage <i>location</i> ({@link PlannerInput#storePriority()}), and each direction reads it in its own place. When
 * storing, {@link #collectStorage} orders by it, <b>higher first</b>, only the locations the rules above it left equal.
 * When taking out of storage, {@link #planOutOfStorage} (RETRIEVE and SUPPLY) and {@link #planFill} (the fluid's bay and
 * the empty containers' rack) order by it, <b>lowest first</b>, as their first key and before travel time, so what a
 * player fills first is emptied last and an overflow is drained before the racks, even when it is farther away. The
 * station fallback ({@link #selectStation}) and the accepting ports ({@link #collectPorts}) pass
 * {@link #NEUTRAL_PRIORITY} or their own strength. On a reroute with {@code allowRejected} the priority is still below
 * the filter class, so a priority can never lift a rejecting location above an accepting one.
 * <p>
 * <b>Accepting warehouse ports</b> (M17, issue #12, ADR-029): a port is a <b>target</b> and nothing else. It is never a
 * source, so retrieval cannot see it — {@link #planOutOfStorage} iterates {@code stock().locationsOf(key)} and a station
 * buffer is never in the stock index, which is what makes "items in a port are never fetched back, never counted as
 * stock and never re-stored" structural rather than a rule. Its rank is read in exactly two methods,
 * {@link #collectPorts} and nothing else, and the sign became the ranking's first key while the magnitude reuses M16's
 * priority key, so M17 added one comparator key in total.
 *
 * @param <K> item key type
 * @param <L> location type
 */
public final class JobPlanner<K, L> {
    /** Default for {@link PlannerInput#liveSimulationBudget()}. */
    public static final int DEFAULT_LIVE_SIMULATION_BUDGET = 64;
    /**
     * How many accepting warehouse ports one run may offer per item key ({@link #collectPorts}, M17, issue #12).
     * <p>
     * A port consults neither the capacity estimate nor the refusal memory, so — unlike a storage location — it costs one
     * live simulation per key per run for as long as it is gated open. That cost was argued from "the handful of ports an
     * aisle has", which nothing enforced: an aisle has up to {@code maxAisleLength × maxMastHeight × 2} rack positions,
     * so a rack wall of accepting ports could spend the whole {@link PlannerInput#liveSimulationBudget()} on ports every
     * run and never reach a storage location at all — while a heavily restricted <i>warehouse</i> cannot, which is
     * exactly the asymmetry ADR-021 exists to remove. This enforces the claim instead: the port candidates are ranked
     * first and only the best ones are offered, so the cost of the port stage is bounded whatever a player builds.
     * <p>
     * Well above any real build and far below the budget, so an aisle with this many accepting ports or fewer — every
     * aisle anybody builds, and every test — ranks and offers all of them, literally unchanged. Beyond it the ranking
     * still decides <b>which</b> ports are dropped, so a dedicated or higher-ranked port is never cut in favour of a
     * weaker one, and dropping a port is the safe direction in any case: it sends items to storage or backs the input up
     * instead of exporting them, and exporting is the irreversible half.
     */
    public static final int MAX_PORT_CANDIDATES = 12;
    /**
     * How many <b>collecting</b> warehouse ports one run may really examine ({@link #planCollect}, M18, issue #13).
     * <p>
     * The same bound as {@link #MAX_PORT_CANDIDATES} and for the same enforced-not-assumed reason: a collect source costs
     * one live {@code simulateExtract} plus a storage candidate walk, and an aisle has up to
     * {@code maxAisleLength × maxMastHeight × 2} rack positions, so a rack wall of collecting ports could otherwise spend
     * the whole {@link PlannerInput#liveSimulationBudget()} before a storage location or an input station is reached.
     * <p>
     * Sources beyond it are simply not examined <b>this run</b>; the arrival cursor moves on regardless, so the next runs
     * reach them and nothing starves ({@link PlanResult#nextArrivalCursor()}). Dropping a collect source is the safe
     * direction in any case: it leaves the items in the player's machine, where they already are.
     */
    public static final int MAX_COLLECT_CANDIDATES = 12;
    /**
     * Capacity estimate meaning "unknown, ask the live inventory". A location without a snapshot (counts restored from
     * a save) and a snapshot that cannot judge its own slots (a drawer-like slot at exactly one stack,
     * {@link CapacityMath#capacityUnknown}) both answer it, and the capacity gate in {@link #collectStorage} therefore
     * ranks them for the live simulate instead of excluding them.
     */
    public static final long UNKNOWN_CAPACITY = CapacityMath.UNKNOWN_CAPACITY;
    /** Filter rank of a candidate no store filter applies to (stations, retrieve sources): neither better nor worse. */
    private static final int NEUTRAL_FILTER_RANK = FilterMatch.UNFILTERED.storeRank();
    /**
     * Storage priority of a candidate no priority applies to (M16, issue #11): the station fallback
     * ({@link #selectStation}) passes it literally, so stations are ranked free of priorities <b>by construction</b>
     * rather than by a check. It is also the value of an unprioritised storage location, so a warehouse nobody
     * prioritised ranks exactly as it did before M16.
     */
    private static final int NEUTRAL_PRIORITY = 0;
    /**
     * Rank class of an accepting warehouse port that takes items <b>before</b> they are stored (M17, issue #12): a
     * positive port rank, the diversion.
     */
    private static final int CLASS_DIVERSION = 0;
    /**
     * Rank class of a storage location, and the class every path that does not store passes literally (retrieval
     * sources, station fallbacks). It sits between the two port classes, which is the whole of "storage always wins over
     * an overflow, a diversion always wins over storage": it is the only place those two sentences are written down.
     */
    private static final int CLASS_STORAGE = 1;
    /** Rank class of an accepting warehouse port that only receives what no storage location took: the overflow. */
    private static final int CLASS_OVERFLOW = 2;
    /** The rank of a port that is none: {@link PlannerInput#portRank()} answering this drops the candidate. */
    private static final int NOT_A_PORT = 0;

    /** Simulated extraction from a live inventory: how many of {@code key} could be taken now, up to the maximum. */
    @FunctionalInterface
    public interface LiveExtract<K, L> {
        int simulateExtract(L location, K key, int maxAmount);
    }

    /** Simulated insertion into a live inventory: how many of {@code amount} items of {@code key} it accepts now. */
    @FunctionalInterface
    public interface LiveInsert<K, L> {
        int simulateInsert(L location, K key, int amount);
    }

    /** Upper-bound estimate of how many items of a key a location accepts, or {@link #UNKNOWN_CAPACITY}. */
    @FunctionalInterface
    public interface InsertEstimate<K, L> {
        long estimateInsertable(L location, K key);

        /** Every location may accept anything; only the live simulation decides. */
        static <K, L> InsertEstimate<K, L> unknown() {
            return (location, key) -> UNKNOWN_CAPACITY;
        }

        /**
         * Estimates from the index snapshots ({@link InventorySnapshot#insertable}); unknown for locations without a
         * snapshot (e.g. counts restored from a save) and for a snapshot whose only slots for the key cannot be judged
         * ({@link CapacityMath#capacityUnknown}).
         */
        static <K, L> InsertEstimate<K, L> fromSnapshots(StockView<K, L> stock, ToIntFunction<? super K> maxStackSize) {
            Objects.requireNonNull(stock, "stock");
            Objects.requireNonNull(maxStackSize, "maxStackSize");
            return (location, key) -> stock.snapshotOf(location)
                    .map(snapshot -> snapshot.insertable(key, maxStackSize.applyAsInt(key)))
                    .orElse(UNKNOWN_CAPACITY);
        }
    }

    /**
     * The candidate ranking, lower first: <b>where the items go at all</b> (the target class, M17) → <b>hard rules</b>
     * (the store filter) → <b>automatic tidiness</b> (consolidation, item-type grouping) → <b>explicit player
     * preference</b> (the storage priority, M16, and an accepting port's strength) → <b>cost</b> (travel time) →
     * <b>stability</b> (index order, which makes this a strict total order on distinct candidates).
     * <p>
     * The <b>target class</b> is the first key because "a diversion takes items before they are stored" and "storage
     * always wins over an overflow" are statements about <i>which kind of place</i> the items go to, and they must hold
     * against every other rule — a diversion beats even a {@link FilterMatch#DEDICATED} location, an overflow loses to
     * every location that may take the item. The sign of a port's rank became this class and its magnitude reuses the
     * M16 priority key, so M17 adds <b>one</b> key rather than one per property (ADR-028's promised shape).
     * <p>
     * The priority is compared with {@link Integer#compare} of the swapped operands rather than by negating a value, so
     * a range widened later cannot trip over {@code -Integer.MIN_VALUE}. Adding either key changed nothing for a
     * warehouse without priorities or accepting ports: the key answers 0 for every pair, and {@code thenComparing}
     * consults the next key exactly then, so the comparator is the same function it was before M16 and before M17 (see
     * {@link PlannerInput#NO_PRIORITY}, {@link PlannerInput#NO_PORT_RANK}).
     */
    private static final Comparator<Candidate<?>> RANKING = Comparator
            .comparingInt((Candidate<?> candidate) -> candidate.rankClass())
            .thenComparingInt(Candidate::filterRank)
            .thenComparing((Candidate<?> candidate) -> !candidate.consolidates())
            .thenComparing((Candidate<?> candidate) -> !candidate.compatible())
            .thenComparing((a, b) -> Integer.compare(b.priority(), a.priority()))
            .thenComparing((a, b) -> ItemHome.compareHolding(a.held(), a.order(), b.held(), b.order()))
            .thenComparingLong(Candidate::travelTicks)
            .thenComparingInt(Candidate::order);
    /**
     * The ranking of the sources a retrieve or a supply takes out of storage, lower first (issue #47, ADR-078): the
     * storage priority <b>lowest first</b> → travel time → index order. It is the mirror of the priority key in
     * {@link #RANKING}: what a player fills first is emptied last, so an overflow chest at priority 0 is drained before
     * racks at a higher priority, even when it is farther away, and only among sources of the same priority does the
     * shortest path decide.
     * <p>
     * A comparator of its own rather than {@link #RANKING} with a negated priority, so a range widened later cannot trip
     * over {@code -Integer.MIN_VALUE}. The keys of {@link #RANKING} above the priority are constants for a source (class,
     * filter, consolidation, compatibility), so with every priority at 0 this is exactly the order the sources were tried
     * in before issue #47 — travel time, then index order — and the same sequence of live extracts.
     */
    private static final Comparator<Candidate<?>> SOURCE_RANKING = Comparator
            .comparingInt((Candidate<?> candidate) -> candidate.priority())
            .thenComparingLong(Candidate::travelTicks)
            .thenComparingInt(Candidate::order);

    private final Function<? super L, RackPosition> positions;
    private final Supplier<UUID> idFactory;

    /** A planner with random job ids. */
    public JobPlanner(Function<? super L, RackPosition> positions) {
        this(positions, UUID::randomUUID);
    }

    /**
     * @param positions maps a location to its aisle-local rack position (identity for {@code RackPosition} locations)
     * @param idFactory creates job ids (deterministic in tests)
     */
    public JobPlanner(Function<? super L, RackPosition> positions, Supplier<UUID> idFactory) {
        this.positions = Objects.requireNonNull(positions, "positions");
        this.idFactory = Objects.requireNonNull(idFactory, "idFactory");
    }

    /** Plans at most one job (§7.1). */
    public PlanResult<K, L> plan(PlannerInput<K, L> input) {
        Objects.requireNonNull(input, "input");
        Budget budget = new Budget(input.liveSimulationBudget());
        Set<NoJobReason> reasons = EnumSet.noneOf(NoJobReason.class);
        List<L> inputs = input.inputs();
        List<L> collectSources = input.collectSources();
        // One round robin over both kinds of arrival (M18, issue #13): the input stations, then the collecting ports. A
        // separate stage after storing would starve collecting for as long as any input is permanently non-empty — which
        // is exactly the production loop collecting exists for (a belt keeps feeding the input while the machine's result
        // chest fills). The accepted consequence is that an input can be delayed by one trip behind a collecting port,
        // which is precisely how two input stations already treat each other.
        int arrivals = inputs.size() + collectSources.size();
        int start = arrivals == 0 ? 0 : Math.floorMod(input.inputCursor(), arrivals);
        boolean work = false;
        int collectsExamined = 0;
        /**
         * The first collect source this run did not examine because {@link #MAX_COLLECT_CANDIDATES} was reached, or -1.
         * Once it is set it becomes the cursor of <b>every</b> return of the arrival walk — the empty one and the ones
         * that found a job — because a run leaving its own cursor there would make the run after it examine the same
         * sources again and never reach the ones beyond the cap. This is what makes "the cap drops a source for one run,
         * not for ever" true, also next to an input station that plans a job on every single run.
         */
        int cappedCursor = -1;
        // Why each input station this run surveyed got no job, for that station's own goggles (issue #53).
        Map<L, NoJobReason> storeReasons = new LinkedHashMap<>();

        for (PlannerInput.OpenRequest<K, L> request : input.requests()) {
            long need = request.remaining() - Math.max(0L, input.reservations().committedToRequest(request.id()));
            if (need <= 0)
                continue;
            work = true;
            Optional<PlannedJob<K, L>> job = request.kind() == RequestKind.FILL
                    ? planFill(input, request, (int) need, budget, reasons, NoJobReason.OUTPUT_FULL)
                    : planRetrieve(input, request, (int) need, budget, reasons);
            if (job.isPresent())
                return new PlanResult<>(job, reasons, start);
            if (budget.exhausted) {
                reasons.add(NoJobReason.BUDGET_EXHAUSTED);
                return new PlanResult<>(Optional.empty(), reasons, start);
            }
        }

        for (PlannerInput.SupplyNeed<K, L> supply : input.supplies()) {
            long need = supply.remaining() - Math.max(0L, input.reservations().committedToRequest(supply.id()));
            // A pour reserves nothing in the item ledger (issue #70): what its line already has in flight is counted
            // here, so a tank line whose whole remainder is on its way is no work rather than work without a reason.
            if (supply.poured())
                need -= Math.max(0L, input.tankSupply().inFlight(supply.id()));
            // Less than one portion left (ADR-095) is no trip: a filling station would refuse it.
            if (need <= 0 || need < supply.portionMb())
                continue;
            work = true;
            Optional<PlannedJob<K, L>> job = planSupply(input, supply, (int) need, budget, reasons);
            if (job.isPresent())
                return new PlanResult<>(job, reasons, start);
            if (budget.exhausted) {
                reasons.add(NoJobReason.BUDGET_EXHAUSTED);
                return new PlanResult<>(Optional.empty(), reasons, start);
            }
        }

        for (int i = 0; i < arrivals; i++) {
            int index = (start + i) % arrivals;
            // Where the next run starts, whatever this one returns: the first source the cap dropped if there was one,
            // otherwise the arrival after this one. Honoured on *every* return of this walk, not only on the empty one —
            // a run that hit the cap among the collect sources and then wrapped round to an input station that produced
            // the job is exactly the run in which the skipped sources need it, and leaving the input's own cursor there
            // would make the next run examine the same leading MAX_COLLECT_CANDIDATES sources again, for ever.
            int next = cappedCursor >= 0 ? cappedCursor : (index + 1) % arrivals;
            if (index >= inputs.size()) {
                L source = collectSources.get(index - inputs.size());
                // Beyond the cap the source is not examined this run; the cursor is left here instead, so the next run
                // starts at the first source this one skipped (MAX_COLLECT_CANDIDATES).
                if (collectsExamined >= MAX_COLLECT_CANDIDATES) {
                    if (cappedCursor < 0)
                        cappedCursor = index;
                    continue;
                }
                if (!input.available().test(source))
                    continue;
                InventorySnapshot<K> held = input.collectBuffers().apply(source);
                if (held == null || held.isEmpty())
                    continue;
                work = true;
                collectsExamined++;
                Optional<PlannedJob<K, L>> job = planCollect(input, source, held, budget, reasons);
                if (job.isPresent())
                    return new PlanResult<>(job, reasons, next);
                if (budget.exhausted) {
                    reasons.add(NoJobReason.BUDGET_EXHAUSTED);
                    return new PlanResult<>(Optional.empty(), reasons, next);
                }
                continue;
            }
            L station = inputs.get(index);
            if (!input.available().test(station))
                continue;
            InventorySnapshot<K> buffer = input.inputBuffers().apply(station);
            if (buffer == null || buffer.isEmpty())
                continue;
            // A Recipe Selector station's return input stores only the products the station expects (ADR-085,
            // quarantine): a held key stays in the input, costs nothing and is no work, so an input holding nothing
            // else is skipped exactly like an empty one and its stray item is left for the player to see.
            List<K> storable = storableKeys(input, station, buffer);
            if (storable.isEmpty())
                continue;
            work = true;
            RackPosition stationPos = position(station);
            long toStation = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(),
                    stationPos.branch(), stationPos.x(), stationPos.y());
            // Why this input got no job: "no room anywhere" and "no filter accepts these items" are different problems
            // for the player, and only the first is relieved by a retrieval (ADR-021, §7.4).
            StoreSurvey survey = new StoreSurvey();
            for (K key : storable) {
                // What the buffer holds that no other crane's job will already pick (issue #14, ADR-075): with one
                // crane nothing is reserved here while it plans, so this is the buffer's own count.
                long buffered = Math.max(0L, buffer.count(key) - input.reservations().reservedBuffer(station, key));
                // What one trip can carry of this key, whatever it ends up being carried to. This bounds an accepting
                // port's amount (M17): a port is not storage, so no stock rule's maximum applies to it.
                int portLimit = limit(buffered, input.carryLimit().applyAsInt(key));
                if (portLimit < 1)
                    continue;
                // A stock rule's maximum decides before anything else costs something: one lookup, no candidate walk,
                // no estimate, no live call and no remembered refusal (M15, issue #3). Partial storing is normal and
                // exact — stock 1990, maximum 2048 and a buffer of 64 store 58 and leave 6 in the input on purpose.
                // It gates the STORAGE candidates only: an item at its maximum contributes none at all and still
                // reaches the accepting ports, which is the whole reason an overflow exists (M17).
                long headroom = input.storeHeadroom().applyAsLong(key);
                if (headroom <= 0) {
                    // The key is not skipped any more, but it contributes no storage candidate: the buffer's other item
                    // types and then the next input are tried as before, so one capped item never blocks a station.
                    survey.atMaximum = true;
                }
                int storageLimit = headroom <= 0 ? 0
                        : limit(Math.min(buffered, headroom), input.carryLimit().applyAsInt(key));
                Optional<Selection<L>> selection = selectStoreTarget(input, key, portLimit, storageLimit, null,
                        stationPos.branch(), stationPos.x(), stationPos.y(), toStation, budget, survey);
                if (selection.isPresent()) {
                    L target = selection.get().location();
                    TransportJob<K, L> job = selection.get().kind() == LocationKind.STORAGE
                            ? TransportJob.store(newId(), station, target, key, selection.get().amount())
                            : TransportJob.storeToPort(newId(), station, target, key, selection.get().amount());
                    return new PlanResult<>(Optional.of(new PlannedJob<>(job, tripTicks(input, job))),
                            reasons, next, Map.of(), storeReasons);
                }
                if (budget.exhausted) {
                    reasons.add(NoJobReason.BUDGET_EXHAUSTED);
                    return new PlanResult<>(Optional.empty(), reasons, next, Map.of(), storeReasons);
                }
            }
            NoJobReason stationReason = survey.reason();
            reasons.add(stationReason);
            storeReasons.put(station, stationReason);
        }
        int cursor = cappedCursor < 0 ? start : cappedCursor;
        // Relocations last (issue #46, ADR-079): every stage above returns as soon as it has a job and as soon as the
        // budget is spent, so a crane is only ever sent to tidy up when nobody waits for it and nothing arrived. The
        // cursor is the one the empty return hands back, so a relocation never moves the arrival round robin, and it
        // adds no reason: an optimizer that finds nothing must not change what the goggles say about storing.
        Map<UUID, RelocationReason> exhausted = new LinkedHashMap<>();
        if (!input.relocations().isEmpty()) {
            Optional<PlannedJob<K, L>> relocation = planRelocations(input, budget, exhausted);
            if (relocation.isPresent())
                return new PlanResult<>(relocation, reasons, cursor, exhausted, storeReasons);
        }
        if (!work)
            reasons.add(NoJobReason.NO_WORK);
        return new PlanResult<>(Optional.empty(), reasons, cursor, exhausted, storeReasons);
    }

    /**
     * The keys of {@code buffer} the store plan may move out of input station {@code station}: every key the input
     * holds, in the buffer's own order, minus those {@link PlannerInput#storeHeld()} keeps there (ADR-085).
     */
    private static <K, L> List<K> storableKeys(PlannerInput<K, L> input, L station, InventorySnapshot<K> buffer) {
        List<K> storable = new ArrayList<>();
        for (K key : buffer.keys()) {
            if (!input.storeHeld().test(station, key))
                storable.add(key);
        }
        return storable;
    }

    /**
     * Finds a new target for {@code amount} items of {@code key} left in the handling head of a job of {@code type}
     * whose target {@code failedTarget} failed (§8). The crane position of {@code input} is the travel origin.
     * <p>
     * Four steps, in this order:
     * <ol>
     * <li>every place that keeps the items as items in the warehouse ({@link #planRerouteKeepingItem}): storage, and for
     * a {@code STORE} or a {@code COLLECT} job the input stations;</li>
     * <li>a storage location {@link PlannerInput#keptAsItem()} left out of the first step, if it really takes them (a
     * fluid bay, which drains the container; ADR-089 amendment). A crane that holds takes no job, so it could not even
     * fetch something to free a shelf. Never for a {@code RELOCATE}, whose targets exclude such places anyway;</li>
     * <li>for a {@code STORE} or a {@code COLLECT} job, an input station {@link PlannerInput#keptAsItem()} left out of
     * the first step (a Recipe Selector's return input, whose quarantine may keep the item there);</li>
     * <li>the places that take the items out of the racks for somebody else ({@link #selectExport}): the accepting
     * ports for a {@code STORE} job, the output stations that did not ask for them for a {@code RETRIEVE} or a
     * {@code FILL} one.</li>
     * </ol>
     * With nothing {@linkplain PlannerInput#keptAsItem() kept as an item} the second step has no candidate, and the
     * ladder is the one of the job type alone. So the rule never takes a target away from a reroute, and a bay stays
     * ahead of every export.
     * <p>
     * One empty answer is not "nothing takes them": when only one of the last two steps is left although the
     * {@code failedTarget} is a kept location that takes the whole carry, nothing is answered. That is a fluid bay refused at the drop for a place
     * that is gone by now ({@link #refusedBayStillTakes}). The failed target is never answered, so the crane holds for
     * one retry, which names no failed target and finds that location in the second step.
     *
     * A location that takes a carry {@linkplain PlannerInput#allOrNothing() whole or not at all} is offered the carry
     * only when it takes <b>all</b> of it, and is skipped otherwise (M30 review fix, issue #21): the amount is already
     * in the handling head and cannot be made smaller, so such a location would refuse on arrival and the ladder would
     * send the carry to the next one — with two of them, for ever. Every ordinary inventory is unaffected and may
     * still take part of the carry.
     *
     * @param failedTarget the target to exclude, or {@code null} (a hold retry: every location may be chosen)
     * @return the best target that accepts at least one item in the live simulation, or empty (hold the items); each
     * part of the ladder has its own {@link PlannerInput#liveSimulationBudget()}: four for a {@code STORE} reroute
     * (storage, the input stations, the locations kept as items, the accepting ports), three for a {@code RETRIEVE} or a
     * {@code FILL} one (storage, the kept locations, the output stations) and for a {@code COLLECT} one (storage, the
     * input stations, the kept locations), two for a {@code SUPPLY} one (storage, the kept locations) and one for a
     * {@code RELOCATE} one, plus one call at the failed target before an export. Without a kept location its budget is
     * not touched. A kept input station adds one part, with its own budget, to a {@code STORE} or a {@code COLLECT}
     * reroute
     * @throws IllegalArgumentException if {@code amount < 1}
     */
    public Optional<RerouteTarget<L>> planReroute(PlannerInput<K, L> input, K key, int amount, JobType type,
            @Nullable L failedTarget) {
        // A pour's fluid is never an item to put down somewhere (issue #70): planPourReroute is its only reroute. The
        // same holds for every tank trip of issue #77.
        if (type.carriesFluid())
            return Optional.empty();
        Optional<RerouteTarget<L>> keeping = planRerouteKeepingItem(input, key, amount, type, failedTarget);
        if (keeping.isPresent() || type == JobType.RELOCATE)
            return keeping;
        List<Candidate<L>> draining = new ArrayList<>();
        collectStorage(input, draining, key, amount, failedTarget, input.craneBranch(), input.craneX(), input.craneY(),
                0L, advisoryFilters(type), null, Integer.MIN_VALUE, true);
        draining.sort(RANKING);
        Optional<RerouteTarget<L>> kept = tryInsert(input, draining, key, new Budget(input.liveSimulationBudget()), true)
                .map(Selection::target);
        if (kept.isPresent())
            return kept;
        Optional<RerouteTarget<L>> last = selectKeptInput(input, key, amount, type, failedTarget)
                .or(() -> selectExport(input, key, amount, type, failedTarget));
        if (last.isPresent() && refusedBayStillTakes(input, key, amount, type, failedTarget))
            return Optional.empty();
        return last;
    }

    /** The third step of {@link #planReroute}: the input stations {@link PlannerInput#keptAsItem()} names. */
    private Optional<RerouteTarget<L>> selectKeptInput(PlannerInput<K, L> input, K key, int amount, JobType type,
            @Nullable L failedTarget) {
        if (type != JobType.STORE && type != JobType.COLLECT)
            return Optional.empty();
        return selectStation(input, inputsByRule(input, key, true), LocationKind.INPUT, key, amount, failedTarget,
                new Budget(input.liveSimulationBudget()), true).map(Selection::target);
    }

    /** The input stations {@link PlannerInput#keptAsItem()} names for {@code key} ({@code named}), or all others. */
    private static <K, L> List<L> inputsByRule(PlannerInput<K, L> input, K key, boolean named) {
        List<L> result = new ArrayList<>(input.inputs().size());
        for (L station : input.inputs()) {
            if (input.keptAsItem().test(station, key) == named)
                result.add(station);
        }
        return result;
    }

    /**
     * The first step of {@link #planReroute}: the best target that keeps the items as items in the warehouse, so a
     * storage location {@link PlannerInput#keptAsItem()} does not name or, for a {@code STORE} or a {@code COLLECT}
     * job, an input station it does not name; never an output station or a port. Asked on its own at a drop into a fluid bay: only while
     * this finds a place is the bay refused (ADR-089 amendment), so a carry sent to a bay in the second step is
     * accepted there.
     */
    public Optional<RerouteTarget<L>> planRerouteKeepingItem(PlannerInput<K, L> input, K key, int amount,
            JobType type, @Nullable L failedTarget) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        if (amount < 1)
            throw new IllegalArgumentException("amount must be at least 1: " + amount);
        Budget budget = new Budget(input.liveSimulationBudget());
        int branch = input.craneBranch();
        double x = input.craneX();
        double y = input.craneY();
        return switch (type) {
            // Storing leftovers is still storing, so a rejecting filter drops the location here as in the store plan,
            // and the fallback is an input buffer. The accepting ports come last of all (selectExport).
            case STORE -> selectStorage(input, key, amount, failedTarget, branch, x, y, 0L, budget,
                    advisoryFilters(type), null, true)
                    .map(Selection::target)
                    .or(() -> selectStation(input, inputsByRule(input, key, false), LocationKind.INPUT, key,
                            amount, failedTarget,
                            new Budget(input.liveSimulationBudget()), true).map(Selection::target));
            // Back into storage first: another output never asked for these items (its own requests are served by
            // their own jobs), so delivering there would over-deliver. Only when no storage location accepts them
            // (selectExport).
            // Store filters are advisory here (M8 review fix): these items already left the warehouse, so a location
            // whose filter rejects them is ranked last rather than dropped — otherwise a location that was
            // re-dedicated while its stock was inside could not take that stock back, and a fully partitioned aisle
            // could park the crane in HOLDING for ever (§8).
            // A fill trip's leftovers are a retrieve's (M31, ADR-073): storage first with advisory filters, then an output
            // that did not ask for them, never a port. With empties in the head that is a shelf — a bay never takes an
            // empty container (its insert answer is drain-only) — and with a filled container a bay dedicated to its
            // fluid outranks every shelf, so cancelled lava goes back where it came from (the owner's decision 2). While
            // that lava bucket is awaited as an item, the shelves come first and the bay right after them.
            case RETRIEVE, FILL -> selectStorage(input, key, amount, failedTarget, branch, x, y, 0L, budget,
                    advisoryFilters(type), null, true)
                    .map(Selection::target);
            // Supply leftovers go back into storage and nowhere else: nobody requested them at a station, and putting
            // them into an output would hand a player ingredients they never asked for (ADR-024). Rejecting filters
            // are advisory here for the same reason as on a retrieve reroute — these items already left the warehouse.
            // Retrieve and supply leftovers are never offered to an accepting port (M17): only items the warehouse chose
            // not to store may leave through one, so a player can reason that what comes out of a port is surplus and
            // the mod never quietly feeds a shredder with items somebody requested.
            case SUPPLY -> selectStorage(input, key, amount, failedTarget, branch, x, y, 0L, budget,
                    advisoryFilters(type), null, true)
                    .map(Selection::target);
            // Relocated items go back into storage and nowhere else, exactly like supply leftovers (issue #46, ADR-079):
            // JobType.RELOCATE allows no other target, so they can never leave the warehouse. Filters are advisory for
            // the same reason, and the location they came from may take them back. There is deliberately no priority
            // floor - going back down is better than holding - but a fluid bay is excluded exactly as in the plan
            // (PlannerInput#relocateTarget), or a filled container would be drained.
            case RELOCATE -> selectRelocationStorage(input, key, amount, failedTarget, branch, x, y, budget)
                    .map(Selection::target);
            // Collected items are storing items (M18, issue #13), so a rejecting filter drops the location as in the
            // store plan, and the fallback is an input buffer — from where they are stored normally. A port is
            // deliberately <b>not</b> the last resort here, unlike a store reroute: JobType.COLLECT does not allow an
            // OUTPUT target at all, which is what keeps a diversion from defeating the headroom that stopped the
            // collecting in the first place (§5, guard 2). The station fallback gets its own budget, so storage
            // candidates that used it up never hide an input that accepts the items.
            case COLLECT -> selectStorage(input, key, amount, failedTarget, branch, x, y, 0L, budget,
                    advisoryFilters(type), null, true)
                    .map(Selection::target)
                    .or(() -> selectStation(input, inputsByRule(input, key, false), LocationKind.INPUT, key,
                            amount, failedTarget,
                            new Budget(input.liveSimulationBudget()), true).map(Selection::target));
            // Fluid in a crane's tank is no item (issue #70, #77): it goes back into a bay through planPourReroute only.
            case POUR, TANK_COLLECT, TANK_DELIVER, TANK_RECLAIM -> Optional.empty();
        };
    }

    /**
     * Whether a reroute of {@code type} ranks a rejecting store filter last instead of dropping the location: true for
     * items that had already left storage.
     */
    private static boolean advisoryFilters(JobType type) {
        return type == JobType.RETRIEVE || type == JobType.FILL || type == JobType.SUPPLY;
    }

    /**
     * The last step of {@link #planReroute}: the places that take the carry out of the racks.
     * <p>
     * For a {@code STORE} job the accepting ports, whatever their rank says (M17): putting items back into an input is
     * reversible and exporting them is not, and it converges to the same outcome anyway, because the next store plan
     * offers them to the port. The port list is the gated one, so "off means off" holds on a reroute too, and a port's
     * filter is hard here — which cannot park the crane, because advisory-filter storage is still a target and HOLDING
     * is still the floor. For a {@code RETRIEVE} or a {@code FILL} job the output stations, never a port. No other job
     * type has such a step.
     */
    private Optional<RerouteTarget<L>> selectExport(PlannerInput<K, L> input, K key, int amount, JobType type,
            @Nullable L failedTarget) {
        Budget budget = new Budget(input.liveSimulationBudget());
        return switch (type) {
            case STORE -> selectPorts(input, key, amount, failedTarget, input.craneBranch(), input.craneX(),
                    input.craneY(), budget, true).map(Selection::target);
            case RETRIEVE, FILL -> selectStation(input, withoutPorts(input, input.outputs()), LocationKind.OUTPUT, key,
                    amount, failedTarget, budget, true).map(Selection::target);
            case SUPPLY, COLLECT, RELOCATE, POUR, TANK_COLLECT, TANK_DELIVER, TANK_RECLAIM -> Optional.empty();
        };
    }

    /**
     * Whether {@code failedTarget} is a storage location {@link PlannerInput#keptAsItem()} names that would take all of
     * this carry now. A fluid bay that is full, capped or of another fluid answers no, and so does every location while
     * nothing is awaited. One that answers yes was refused only because there was a better place for the container, and
     * an export must not take its turn: it ranks ahead of every export (ADR-089 amendment). It is not answered either,
     * since the failed target never is, which keeps a reroute from sending the crane straight back; the hold retry asks
     * again with no failed target.
     */
    private boolean refusedBayStillTakes(PlannerInput<K, L> input, K key, int amount, JobType type,
            @Nullable L failedTarget) {
        if (failedTarget == null || !input.keptAsItem().test(failedTarget, key))
            return false;
        List<Candidate<L>> candidates = new ArrayList<>();
        collectStorage(input, candidates, key, amount, null, input.craneBranch(), input.craneX(), input.craneY(), 0L,
                advisoryFilters(type), null, Integer.MIN_VALUE, true);
        candidates.removeIf(candidate -> !candidate.location().equals(failedTarget));
        return tryInsert(input, candidates, key, new Budget(input.liveSimulationBudget()), true).isPresent();
    }

    // --- retrieve ------------------------------------------------------------------------------------------------

    private Optional<PlannedJob<K, L>> planRetrieve(PlannerInput<K, L> input, PlannerInput.OpenRequest<K, L> request,
            int need, Budget budget, Set<NoJobReason> reasons) {
        return planOutOfStorage(input, request.key(), request.output(), request.id(), JobType.RETRIEVE, need,
                NoJobReason.OUTPUT_FULL, budget, reasons);
    }

    /** One ingredient of a production order, planned exactly like a retrieve but towards its production station. */
    private Optional<PlannedJob<K, L>> planSupply(PlannerInput<K, L> input, PlannerInput.SupplyNeed<K, L> supply,
            int need, Budget budget, Set<NoJobReason> reasons) {
        // A tank line is poured in millibuckets (issue #70, ADR-093) and never falls back to buckets.
        if (supply.poured())
            return planPour(input, supply, need, reasons);
        if (supply.fluid())
            return planFluidSupply(input, supply, need, budget, reasons);
        return planOutOfStorage(input, supply.key(), supply.station(), supply.id(), JobType.SUPPLY, need,
                NoJobReason.PRODUCTION_FULL, budget, reasons);
    }

    /**
     * One <b>fluid line</b> of a production order (issue #55, ADR-089): filled containers a fluid bay makes, delivered to
     * the order's production station by <b>one fill trip</b> ({@link #planFill}) whose request id is the line.
     * <p>
     * At most {@link PlannerInput.FillSupply#MAX_AT_STATION} containers are on their way to or waiting in one station's
     * buffer at a time, counted over <b>every</b> fluid line of that station: what the trips already carry (their
     * reservation backs the line, {@link ReservationView#committedToRequest}) and what stands in the buffer, which the
     * player's own machine has not taken yet ({@link PlannerInput.FillSupply#heldAtStation}). Beyond that the line waits
     * with {@link NoJobReason#PRODUCTION_FULL}, because a third container would stall the drain and everything behind it.
     */
    private Optional<PlannedJob<K, L>> planFluidSupply(PlannerInput<K, L> input,
            PlannerInput.SupplyNeed<K, L> supply, int need, Budget budget, Set<NoJobReason> reasons) {
        long standing = input.fillSupply().heldAtStation(supply.station());
        // Every fluid line of the station, the ones a selector gate keeps out of the supplies included: their trips in
        // flight stand in the buffer's way just the same (issue #55 review).
        Set<UUID> lines = new HashSet<>(input.fillSupply().fluidLinesAt(supply.station()));
        for (PlannerInput.SupplyNeed<K, L> other : input.supplies()) {
            if (other.fluid() && other.station().equals(supply.station()))
                lines.add(other.id());
        }
        for (UUID line : lines)
            standing += Math.max(0L, input.reservations().committedToRequest(line));
        long room = PlannerInput.FillSupply.MAX_AT_STATION - standing;
        if (room < 1) {
            reasons.add(NoJobReason.PRODUCTION_FULL);
            return Optional.empty();
        }
        int wanted = (int) Math.min(need, room);
        return planFill(input, new PlannerInput.OpenRequest<>(supply.id(), supply.key(), wanted, supply.station(),
                RequestKind.FILL), wanted, budget, reasons, NoJobReason.PRODUCTION_FULL);
    }

    /**
     * One <b>fluid line on the tank route</b> (issue #70, ADR-093): one {@code POUR} trip in millibuckets from a fluid
     * bay into the station's tank compartment, its request id the line.
     * <ol>
     * <li>No crane with a tank serves this plan ({@link PlannerInput.TankSupply#canPour()}):
     * {@link NoJobReason#NO_TANK_CRANE}. The line waits; it never turns into a bucket line. The same when no serving
     * tank takes any of the line's fluid ({@link PlannerInput.TankSupply#tankRoom}: a tank holding another fluid).</li>
     * <li>{@code need} is already net of what is in flight for the line ({@link #plan}'s supply pass), so a line whose
     * whole remainder is on its way never gets here.</li>
     * <li>The station: unavailable is {@link NoJobReason#LOCATION_UNAVAILABLE}; no compartment left for the fluid
     * (exactly {@code -1}) is {@link NoJobReason#STATION_TANK_BOUND}; no room in it is
     * {@link NoJobReason#PRODUCTION_FULL}.</li>
     * <li>The bays with the fluid ({@link PlannerInput.TankSupply#bays}), loaded and with fluid left, ranked by storage
     * priority (lowest first, issue #47), then by crane → bay → station ({@link TravelTimeModel#add}), then by index
     * order; none is {@link NoJobReason#NOT_IN_STOCK}.</li>
     * <li>The trip is {@link TankTrip#size} of the station's room, the line's open remainder and the best bay's fluid,
     * and at most the serving tank's room for the fluid, rounded down to whole {@link PlannerInput.SupplyNeed#portionMb
     * portions}; a bay holding less than one portion is no source.</li>
     * </ol>
     * No live call is made: the content layer's answers are already net of every reservation, and the real pump at the
     * bay and the real pour at the station stay authoritative.
     */
    private Optional<PlannedJob<K, L>> planPour(PlannerInput<K, L> input, PlannerInput.SupplyNeed<K, L> supply,
            int need, Set<NoJobReason> reasons) {
        PlannerInput.TankSupply<K, L> tanks = input.tankSupply();
        long tankRoom = tanks.canPour() ? tanks.tankRoom(supply.key()) : 0L;
        if (tankRoom < 1) {
            reasons.add(NoJobReason.NO_TANK_CRANE);
            return Optional.empty();
        }
        long open = need;
        L station = supply.station();
        if (!input.available().test(station)) {
            reasons.add(NoJobReason.LOCATION_UNAVAILABLE);
            return Optional.empty();
        }
        long room = tanks.stationRoom(station, supply.key());
        if (room < 0) {
            reasons.add(NoJobReason.STATION_TANK_BOUND);
            return Optional.empty();
        }
        if (room == 0) {
            reasons.add(NoJobReason.PRODUCTION_FULL);
            return Optional.empty();
        }
        RackPosition stationPos = position(station);
        List<TankCandidate<L>> candidates = new ArrayList<>();
        int order = 0;
        for (PlannerInput.TankBay<L> bay : tanks.bays(supply.key())) {
            int rank = order++;
            if (bay.millibuckets() < supply.portionMb() || !input.available().test(bay.bay()))
                continue;
            RackPosition bayPos = position(bay.bay());
            long travel = TravelTimeModel.add(
                    input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(), bayPos.branch(),
                            bayPos.x(), bayPos.y()),
                    input.travel().travelTicks(bayPos.branch(), bayPos.x(), bayPos.y(), stationPos.branch(),
                            stationPos.x(), stationPos.y()));
            candidates.add(new TankCandidate<>(bay, input.storePriority().applyAsInt(bay.bay()), travel, rank));
        }
        if (candidates.isEmpty()) {
            reasons.add(NoJobReason.NOT_IN_STOCK);
            return Optional.empty();
        }
        candidates.sort(Comparator.comparingInt((TankCandidate<L> candidate) -> candidate.priority())
                .thenComparingLong(TankCandidate::travelTicks)
                .thenComparingInt(TankCandidate::order));
        TankCandidate<L> best = candidates.get(0);
        int size = (int) Math.min(TankTrip.size(room, open, best.bay().millibuckets()), tankRoom);
        // Whole portions only (ADR-095): a filling station fills whole containers and refuses a smaller remainder.
        size -= size % supply.portionMb();
        if (size < 1) {
            reasons.add(NoJobReason.NOT_IN_STOCK);
            return Optional.empty();
        }
        // A fluid output's demand (issue #77, ADR-094) is the same trip into a FLUID_OUTPUT: a TANK_DELIVER whose request
        // is the output's demand id.
        TransportJob<K, L> job = supply.fluidOutput()
                ? TransportJob.tankDeliver(newId(), best.bay().bay(), station, supply.key(), size, supply.id())
                : TransportJob.pour(newId(), best.bay().bay(), station, supply.key(), size, supply.id());
        return Optional.of(new PlannedJob<>(job, tripTicks(input, job)));
    }

    /**
     * Where a pour's leftover fluid goes (issue #70, ADR-093): the nearest bay of
     * {@link PlannerInput.TankSupply#returnBays} that is loaded and has room for all {@code millibuckets},
     * {@code failedTarget} excluded, ties broken by index order. A pour is never rerouted through the item ladder of
     * {@link #planReroute}: fluid goes back into a bay or the crane holds it.
     *
     * <p>
     * Every tank trip of issue #77 ({@link JobType#carriesFluid()}) is rerouted the same way.
     *
     * @return the bay as a {@link LocationKind#STORAGE} target, or empty (hold the fluid)
     * @throws IllegalArgumentException if {@code job} carries no fluid or {@code millibuckets < 1}
     */
    public Optional<RerouteTarget<L>> planPourReroute(PlannerInput<K, L> input, TransportJob<K, L> job,
            @Nullable L failedTarget, int millibuckets) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(job, "job");
        if (!job.type().carriesFluid())
            throw new IllegalArgumentException("job " + job.id() + " is a " + job.type() + " job, not a tank trip");
        if (millibuckets < 1)
            throw new IllegalArgumentException("millibuckets must be at least 1: " + millibuckets);
        RerouteTarget<L> best = null;
        for (PlannerInput.TankBay<L> bay : input.tankSupply().returnBays(job.key())) {
            if (bay.millibuckets() < millibuckets || bay.bay().equals(failedTarget)
                    || !input.available().test(bay.bay()))
                continue;
            RackPosition pos = position(bay.bay());
            long travel = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(),
                    pos.branch(), pos.x(), pos.y());
            if (!TravelTimeModel.isAvailable(travel))
                continue;
            if (best == null || travel < best.travelTicks())
                best = new RerouteTarget<>(bay.bay(), LocationKind.STORAGE, millibuckets, travel);
        }
        return Optional.ofNullable(best);
    }

    /** One bay a pour trip may pump at, ranked by its storage priority, then travel, then index order (issue #70). */
    private record TankCandidate<L>(PlannerInput.TankBay<L> bay, int priority, long travelTicks, int order) {
    }

    /**
     * The shared body of {@link #planRetrieve} and {@link #planSupply}: take {@code need} items of {@code key} out of
     * storage and bring them to {@code target}, which must accept at least one item right now.
     * <p>
     * <b>A retrieve into a room-bound target</b> ({@link PlannerInput#roomBound()}, a warehouse port; M27, issue #18,
     * ADR-065) is sized by that room instead: the one live simulation asks for the whole trip rather than for one item,
     * the trip carries at most what the port takes now, and it is planned only when the port takes the whole trip or
     * at least one full stack ({@link PlannerInput#stackSize()}) of a larger one. Below that the request reports
     * {@code fullReason} and is asked again at the next dispatch, while the planner serves younger requests and stores.
     * Because nothing but this crane puts items into a port and its room can only grow until the drop while the world
     * runs, a crane planned this way never waits in front of a port. (A trip planned before a restart that lowered the
     * port's buffer, or a crane saved waiting before M27, is answered at the drop instead: the content layer takes what
     * the port does not take back into storage.) A terminal and a production station keep the 1-item probe: a craft can
     * put remainders into a terminal's buffer after the plan, and a supply has its own timeout.
     *
     * @param ownerId    the retrieval request or production ingredient line waiting for the items
     * @param fullReason the reason to report when {@code target} accepts nothing, or too little for a room-bound trip
     */
    private Optional<PlannedJob<K, L>> planOutOfStorage(PlannerInput<K, L> input, K key, L target, UUID ownerId,
            JobType type, int need, NoJobReason fullReason, Budget budget, Set<NoJobReason> reasons) {
        int limit = stationRoom(input, target, key, limit(need, input.carryLimit().applyAsInt(key)),
                type == JobType.RETRIEVE, fullReason, budget, reasons);
        if (limit < 1)
            return Optional.empty();
        RackPosition outputPos = position(target);
        List<Candidate<L>> candidates = new ArrayList<>();
        int order = 0;
        for (LocationCount<L> entry : input.stock().locationsOf(key)) {
            int rank = order++;
            L location = entry.location();
            if (!input.available().test(location) || input.extractRefused().test(location, key))
                continue;
            if (entry.count() - input.reservations().reservedStock(location, key) <= 0)
                continue;
            RackPosition pos = position(location);
            long travel = TravelTimeModel.add(
                    input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(), pos.branch(),
                            pos.x(), pos.y()),
                    input.travel().travelTicks(pos.branch(), pos.x(), pos.y(), outputPos.branch(), outputPos.x(),
                            outputPos.y()));
            // The storage priority decides first, lowest first (issue #47, ADR-078): what a player fills first is
            // emptied last. Read only for the real candidates, which are all loaded. A port rank (M17) is never read
            // here: a port is no source.
            int priority = input.storePriority().applyAsInt(location);
            candidates.add(new Candidate<>(location, LocationKind.STORAGE, CLASS_STORAGE, NEUTRAL_FILTER_RANK, false,
                    false, priority, travel, rank, limit));
        }
        candidates.sort(SOURCE_RANKING);
        for (Candidate<L> candidate : candidates) {
            if (!budget.tryUse())
                return Optional.empty();
            long reserved = input.reservations().reservedStock(candidate.location(), key);
            int ask = CapacityMath.toIntClamped(limit + reserved);
            long live = input.liveExtract().simulateExtract(candidate.location(), key, ask);
            long amount = Math.min(limit, live - reserved);
            if (amount > 0) {
                TransportJob<K, L> job = type == JobType.SUPPLY
                        ? TransportJob.supply(newId(), candidate.location(), target, key, (int) amount, ownerId)
                        : TransportJob.retrieve(newId(), candidate.location(), target, key, (int) amount, ownerId);
                return Optional.of(new PlannedJob<>(job, tripTicks(input, job)));
            }
        }
        reasons.add(NoJobReason.NOT_IN_STOCK);
        return Optional.empty();
    }

    /**
     * How much of a trip of at most {@code limit} items of {@code key} the delivery station {@code target} lets the
     * crane set off with, or 0 (with the reason noted) when it may not set off at all — the head
     * {@link #planOutOfStorage} and {@link #planFill} share, so a retrieve and a fill trip answer the same question the
     * same way (M31).
     * <p>
     * The station must be available and take at least one item right now (one live simulation). A <b>room-bound</b>
     * target ({@link PlannerInput#roomBound()}, a warehouse port; M27, ADR-065), asked only when {@code mayBeBound}, must
     * take the whole trip or at least one full stack of a larger one, and bounds the trip by its room.
     *
     * @param mayBeBound whether this kind of trip is sized by a port's room ({@code RETRIEVE} and {@code FILL}, never a
     *                   {@code SUPPLY})
     */
    private int stationRoom(PlannerInput<K, L> input, L target, K key, int limit, boolean mayBeBound,
            NoJobReason fullReason, Budget budget, Set<NoJobReason> reasons) {
        if (!input.available().test(target)) {
            reasons.add(NoJobReason.LOCATION_UNAVAILABLE);
            return 0;
        }
        if (limit < 1)
            return 0;
        if (!budget.tryUse())
            return 0;
        // Asked only for a trip that may be bound, and only after the target was found available: the content layer
        // answers it with one block entity lookup, which must never reach an unloaded position.
        boolean bounded = mayBeBound && input.roomBound().test(target);
        // What other jobs are already bringing there is not in the live room yet (issue #14, ADR-075 section 9): it is
        // asked for on top and taken off again, so a second crane never sets off towards room the first is about to
        // fill. With one crane no other job is in the ledger while it plans, and the question is the old one.
        long inbound = input.reservations().reservedInbound(target);
        int probe = CapacityMath.toIntClamped((bounded ? limit : 1) + inbound);
        int room = CapacityMath.toIntClamped(Math.max(0L, input.liveInsert().simulateInsert(target, key, probe)
                - inbound));
        // The smallest trip worth setting off for: the whole one, or one full stack of a larger one. Without it a port
        // drained item by item would be served item by item, and requests are planned before storing.
        int minimum = bounded ? Math.min(limit, Math.max(1, input.stackSize().applyAsInt(key))) : 1;
        if (room < minimum) {
            reasons.add(fullReason);
            return 0;
        }
        // Before the candidates are built, because every candidate carries the limit.
        return bounded ? Math.min(limit, room) : limit;
    }

    // --- fill (M31, issue #21, ADR-073) ------------------------------------------------------------------------------

    /**
     * One <b>fill request</b>: empty containers out of a rack, filled at a fluid bay, delivered to the request's station
     * — one {@code FILL} job for the whole trip ({@link TransportJob#fill}).
     * <ol>
     * <li>The filled key must still be refillable ({@link PlannerInput.FillSupply#recipe}), else
     * {@link NoJobReason#NOT_IN_STOCK}.</li>
     * <li>The station: {@link #stationRoom}, exactly as for a retrieve, for the <b>filled</b> key — what arrives
     * there.</li>
     * <li>A bay holding the fluid with whole containers to give ({@link PlannerInput.FillSupply#bays}), else
     * {@link NoJobReason#NOT_IN_STOCK}.</li>
     * <li>Empty containers in the index, available and not reserved, else {@link NoJobReason#NO_EMPTY_CONTAINERS}.</li>
     * <li>The amount of one trip is bounded by <b>both</b> carry limits, the empty and the filled one: 16 empty buckets
     * fit one grabber stack, 16 lava buckets do not, and the head has to hold what comes out of the bay
     * ({@code ExchangeDecision}). Buckets therefore travel one per trip, which the owner accepted.</li>
     * <li>Every (rack, bay) pair is ranked by the bay's storage priority, lowest first, then by the rack's, lowest first
     * (issue #47, ADR-078: the fluid and the empties both leave storage, and the fluid is what was asked for), then by
     * crane → rack → bay → station ({@link TravelTimeModel#add}), then by index order, and tried with the live extract
     * at the rack (once per rack) and the live fill at the bay. With every priority at 0 this is the order of M31.</li>
     * </ol>
     * Nothing planned: {@link NoJobReason#NO_EMPTY_CONTAINERS} when no rack really gave an empty container, otherwise
     * {@link NoJobReason#NOT_IN_STOCK} (the bays did not have the fluid after all).
     */
    private Optional<PlannedJob<K, L>> planFill(PlannerInput<K, L> input, PlannerInput.OpenRequest<K, L> request,
            int need, Budget budget, Set<NoJobReason> reasons, NoJobReason fullReason) {
        PlannerInput.FillSupply<K, L> supply = input.fillSupply();
        K filledKey = request.key();
        PlannerInput.FillRecipe<K> recipe = supply.recipe(filledKey).orElse(null);
        if (recipe == null) {
            reasons.add(NoJobReason.NOT_IN_STOCK);
            return Optional.empty();
        }
        K emptyKey = recipe.emptyKey();
        int carry = Math.min(input.carryLimit().applyAsInt(emptyKey), input.carryLimit().applyAsInt(filledKey));
        int limit = stationRoom(input, request.output(), filledKey, limit(need, carry), true, fullReason, budget,
                reasons);
        if (limit < 1)
            return Optional.empty();
        List<PlannerInput.FillBay<L>> bays = new ArrayList<>();
        Map<L, Integer> bayPriorities = new HashMap<>();
        for (PlannerInput.FillBay<L> bay : supply.bays(filledKey)) {
            if (input.available().test(bay.bay())) {
                bays.add(bay);
                // Read once the bay is known loaded, like the rack's below (issue #47, ADR-078).
                bayPriorities.put(bay.bay(), input.storePriority().applyAsInt(bay.bay()));
            }
        }
        if (bays.isEmpty()) {
            reasons.add(NoJobReason.NOT_IN_STOCK);
            return Optional.empty();
        }
        RackPosition stationPos = position(request.output());
        List<FillCandidate<L>> candidates = new ArrayList<>();
        int order = 0;
        for (LocationCount<L> entry : input.stock().locationsOf(emptyKey)) {
            L rack = entry.location();
            if (!input.available().test(rack) || input.extractRefused().test(rack, emptyKey))
                continue;
            if (entry.count() - input.reservations().reservedStock(rack, emptyKey) <= 0)
                continue;
            int rackPriority = input.storePriority().applyAsInt(rack);
            RackPosition rackPos = position(rack);
            long toRack = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(),
                    rackPos.branch(), rackPos.x(), rackPos.y());
            for (PlannerInput.FillBay<L> bay : bays) {
                RackPosition bayPos = position(bay.bay());
                long travel = TravelTimeModel.add(TravelTimeModel.add(toRack,
                        input.travel().travelTicks(rackPos.branch(), rackPos.x(), rackPos.y(), bayPos.branch(),
                                bayPos.x(), bayPos.y())),
                        input.travel().travelTicks(bayPos.branch(), bayPos.x(), bayPos.y(), stationPos.branch(),
                                stationPos.x(), stationPos.y()));
                candidates.add(new FillCandidate<>(rack, bay, bayPriorities.get(bay.bay()), rackPriority, travel,
                        order++));
            }
        }
        if (candidates.isEmpty()) {
            reasons.add(NoJobReason.NO_EMPTY_CONTAINERS);
            return Optional.empty();
        }
        candidates.sort(Comparator.comparingInt((FillCandidate<L> candidate) -> candidate.bayPriority())
                .thenComparingInt(FillCandidate::rackPriority)
                .thenComparingLong(FillCandidate::travelTicks)
                .thenComparingInt(FillCandidate::order));
        // One live extract per rack, however many bays it is paired with: the empties at a rack do not depend on the bay.
        Map<L, Long> extractable = new HashMap<>();
        boolean anyEmpties = false;
        for (FillCandidate<L> candidate : candidates) {
            L rack = candidate.rack();
            Long known = extractable.get(rack);
            if (known == null) {
                if (!budget.tryUse())
                    return Optional.empty();
                long reserved = input.reservations().reservedStock(rack, emptyKey);
                int ask = CapacityMath.toIntClamped(limit + reserved);
                known = Math.max(0L, input.liveExtract().simulateExtract(rack, emptyKey, ask) - reserved);
                extractable.put(rack, known);
            }
            if (known <= 0)
                continue;
            anyEmpties = true;
            int wanted = (int) Math.min(Math.min(limit, known), candidate.bay().wholeContainers());
            if (!budget.tryUse())
                return Optional.empty();
            int amount = Math.min(wanted, supply.liveFill(candidate.bay().bay(), emptyKey, wanted));
            if (amount > 0) {
                TransportJob<K, L> job = TransportJob.fill(newId(), rack, candidate.bay().bay(), emptyKey, amount,
                        request.id());
                return Optional.of(new PlannedJob<>(job, fillTripTicks(input, job, request.output())));
            }
        }
        reasons.add(anyEmpties ? NoJobReason.NOT_IN_STOCK : NoJobReason.NO_EMPTY_CONTAINERS);
        return Optional.empty();
    }

    /**
     * One (rack, bay) pair of a fill trip, ranked by the bay's storage priority, then the rack's, both lowest first
     * (issue #47, ADR-078), then by the travel of its three legs, then by index order.
     */
    private record FillCandidate<L>(L rack, PlannerInput.FillBay<L> bay, int bayPriority, int rackPriority,
            long travelTicks, int order) {
    }

    // --- collect (M18, issue #13) --------------------------------------------------------------------------------

    /**
     * One collecting warehouse port ({@code docs/warehouse-system.md} §3.2.4, M18, issue #13): fetch items out of the
     * inventory behind {@code source} and store them, the mirror image of the store branch with the port in the input
     * station's place.
     * <p>
     * What it does <b>not</b> do, and why each is the loop answer of §5 made structural:
     * <ul>
     * <li>it never offers a <b>port</b> as the target — only {@link #selectStorage} is called, so a diversion, which
     * ignores the headroom, can never receive a collected item (and {@link JobType#COLLECT} would refuse the job anyway);
     * </li>
     * <li>it <b>honours {@link PlannerInput#storeHeadroom()}</b>, and a key with no headroom left yields no job at all.
     * That is the exact opposite of an accepting port, which deliberately ignores it, and the asymmetry is the point: a
     * maximum is what makes an overflow necessary and what makes collecting stop, so the two preconditions of the churn
     * loop are mutually exclusive;</li>
     * <li>it reserves no stock at the source: a foreign inventory is not indexed stock, so two aisles sharing a rack
     * plane may both plan against the same chest and the real extract decides (§8). Within one warehouse the items a
     * job will fetch are held as a buffer reservation (issue #14), so a second crane of it never plans them again.</li>
     * </ul>
     * Why it got no job is answered by {@link StoreSurvey#collectReason()} rather than {@link StoreSurvey#reason()}: a
     * machine that hands out nothing is not a full warehouse, and reporting one would both mislead and arm the aisle's
     * back-off against every input station (M18 review).
     * <p>
     * The port's own <b>filter is hard</b> and answered by the same {@code storeFilter} a storage location's is, so a
     * rejecting key is dropped before any live call. Keys are tried in the cached snapshot's order and fall through to
     * the next key and then to the next source, so one unstorable item never blocks a collecting port — the store
     * branch's refinement, extended.
     *
     * @param held the controller's <b>cached</b> snapshot of the attached inventory; the live extract bounds the amount
     *             and the real pick stays authoritative
     */
    private Optional<PlannedJob<K, L>> planCollect(PlannerInput<K, L> input, L source, InventorySnapshot<K> held,
            Budget budget, Set<NoJobReason> reasons) {
        RackPosition sourcePos = position(source);
        long toSource = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(),
                sourcePos.branch(), sourcePos.x(), sourcePos.y());
        StoreSurvey survey = new StoreSurvey();
        for (K key : held.keys()) {
            // The port's filter first: cheapest test, and a rejected key must not cost a live call (ADR-021). It is
            // noted, because a survey with no flag at all answers "warehouse full" — which is neither true nor harmless
            // here: it is the one reason that arms the aisle's back-off (M18 review).
            FilterMatch filter = Objects.requireNonNull(input.storeFilter().apply(source, key), "storeFilter result");
            if (!filter.allowsStoring()) {
                survey.collectNothingToFetch = true;
                continue;
            }
            // Then a stock rule's maximum, per item type and before any candidate work (M15): a key at its maximum is
            // not collected at all, which is guard 1 of the churn loop.
            long headroom = input.storeHeadroom().applyAsLong(key);
            if (headroom <= 0) {
                survey.atMaximum = true;
                continue;
            }
            // Items another crane's collect job will already pick out of this port are not offered twice (issue #14).
            long reservedHere = input.reservations().reservedBuffer(source, key);
            int limit = limit(Math.min(Math.max(0L, held.count(key) - reservedHere), headroom),
                    input.carryLimit().applyAsInt(key));
            if (limit < 1) {
                survey.collectNothingToFetch = true;
                continue;
            }
            if (!budget.tryUse())
                return Optional.empty();
            // What the machine really hands out right now. A stale snapshot therefore costs one simulation rather than a
            // wasted trip; the real pick still decides, and a zero pick aborts cleanly (§2). Nothing handed out is noted
            // as such and never as a full warehouse: no storage candidate was even looked at yet (M18 review).
            int extractable = CapacityMath.toIntClamped(Math.max(0L,
                    input.liveExtract().simulateExtract(source, key, CapacityMath.toIntClamped(limit + reservedHere))
                            - reservedHere));
            if (extractable < 1) {
                survey.collectNothingToFetch = true;
                continue;
            }
            Optional<Selection<L>> selection = selectStorage(input, key, Math.min(limit, extractable), null,
                    sourcePos.branch(), sourcePos.x(), sourcePos.y(), toSource, budget, false, survey, false);
            if (selection.isPresent()) {
                L target = selection.get().location();
                TransportJob<K, L> job = TransportJob.collect(newId(), source, target, key,
                        selection.get().amount());
                return Optional.of(new PlannedJob<>(job, tripTicks(input, job)));
            }
            if (budget.exhausted)
                return Optional.empty();
        }
        reasons.add(survey.collectReason());
        return Optional.empty();
    }

    // --- relocate (issue #46, ADR-079) ----------------------------------------------------------------------------

    /**
     * The relocation stage: the needs in order, each searched by {@link #planRelocation}, until one produces a job or the
     * budget is spent. A need whose search ended with nothing found while the budget still had calls left is added to
     * {@code exhausted} with why ({@link RelocationReason}, issue #53): nothing more of its key fits anywhere better
     * now. A need the budget cut short is not, so the next run searches it again.
     */
    private Optional<PlannedJob<K, L>> planRelocations(PlannerInput<K, L> input, Budget budget,
            Map<UUID, RelocationReason> exhausted) {
        for (PlannerInput.RelocateNeed<K> need : input.relocations()) {
            RelocationReason[] why = {RelocationReason.NO_ROOM_HIGHER};
            Optional<PlannedJob<K, L>> job = need.merge() ? planMerge(input, need, budget, why)
                    : planRelocation(input, need, budget, why);
            if (job.isPresent())
                return job;
            if (budget.exhausted)
                return Optional.empty();
            exhausted.put(need.id(), why[0]);
        }
        return Optional.empty();
    }

    /**
     * One relocation need: a trip of its key from a storage location to a strictly better one ({@link RelocationRule}).
     * <ol>
     * <li><b>Sources</b> are the locations holding the key per index, available, not known to refuse it and with stock
     * no job has reserved, ranked by {@link #SOURCE_RANKING}: the lowest priority first, the place the optimizer exists
     * to empty, as a retrieve would (issue #47). What the need holds back ({@link PlannerInput.RelocateNeed#heldBack()})
     * is counted off them in that order and stays where it lies.</li>
     * <li><b>Targets</b> are collected once by {@link #collectStorage} with the store plan's own rules (a hard filter,
     * the refusal memory, the estimate less reserved room) above the lowest source priority, without the locations
     * {@link PlannerInput#relocateTarget()} keeps out, and ranked by {@link #RANKING}.</li>
     * <li>For each source in order, the targets that are better <b>for that source</b> are kept, one live extract asks
     * how many of {@code min(movable, carryLimit)} it gives beyond what other jobs reserved there, and
     * {@link #tryInsert} takes the first target that really accepts some of them, ranked with the travel from this
     * source. A source no target is better for is passed over without a live call, which a per-filter-rank maximum of
     * the target priorities decides in one comparison.</li>
     * </ol>
     */
    private Optional<PlannedJob<K, L>> planRelocation(PlannerInput<K, L> input, PlannerInput.RelocateNeed<K> need,
            Budget budget, RelocationReason[] why) {
        K key = need.key();
        int limit = limit(need.movable(), input.carryLimit().applyAsInt(key));
        if (limit < 1) {
            why[0] = RelocationReason.SPOKEN_FOR;
            return Optional.empty();
        }
        List<Candidate<L>> sources = new ArrayList<>();
        Map<L, Long> unreserved = new HashMap<>();
        int order = 0;
        boolean anyHeld = false;
        boolean anyReachable = false;
        for (LocationCount<L> entry : input.stock().locationsOf(key)) {
            int rank = order++;
            L location = entry.location();
            anyHeld |= entry.count() > 0;
            if (!input.available().test(location) || input.extractRefused().test(location, key))
                continue;
            anyReachable = true;
            long free = entry.count() - input.reservations().reservedStock(location, key);
            if (free <= 0)
                continue;
            unreserved.put(location, free);
            RackPosition pos = position(location);
            long travel = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(), pos.branch(),
                    pos.x(), pos.y());
            // The source's own filter decides which targets are no worse a match (RelocationRule): a location that was
            // re-dedicated to something else rejects its own stock and ranks worst, so anything that allows it is better.
            FilterMatch filter = Objects.requireNonNull(input.storeFilter().apply(location, key), "storeFilter result");
            sources.add(new Candidate<>(location, LocationKind.STORAGE, CLASS_STORAGE, filter.storeRank(), false,
                    false, input.storePriority().applyAsInt(location), travel, rank, limit));
        }
        sources.sort(SOURCE_RANKING);
        // What is spoken for stays in the worst places, where a retrieve will take it from (#47): the held-back items
        // are counted off the sources in the very order a retrieve would empty them, and a source left with nothing is
        // no source at all.
        Map<L, Long> keep = new HashMap<>();
        long held = need.heldBack();
        for (Candidate<L> source : sources) {
            if (held <= 0)
                break;
            long kept = Math.min(held, unreserved.get(source.location()));
            keep.put(source.location(), kept);
            held -= kept;
        }
        sources.removeIf(source -> unreserved.get(source.location()) - keep.getOrDefault(source.location(), 0L) <= 0);
        if (sources.isEmpty()) {
            why[0] = !anyHeld ? RelocationReason.NONE_IN_STOCK
                    : anyReachable ? RelocationReason.SPOKEN_FOR : RelocationReason.NOT_REACHABLE;
            return Optional.empty();
        }
        Candidate<L> first = sources.getFirst();
        RackPosition firstPos = position(first.location());
        List<Candidate<L>> targets = new ArrayList<>();
        collectStorage(input, targets, key, limit, null, firstPos.branch(), firstPos.x(), firstPos.y(),
                first.travelTicks(), false, null, first.priority(), false);
        targets.removeIf(candidate -> !input.relocateTarget().test(candidate.location(), key));
        if (targets.isEmpty()) {
            why[0] = whyNothingBetter(input, key, sources);
            return Optional.empty();
        }
        // The highest target priority among the targets no worse a match than each filter rank: a source at or above it
        // has nothing better to go to, so it costs one comparison instead of a walk over every target.
        int[] bestPriority = new int[FilterMatch.REJECTED.storeRank() + 1];
        Arrays.fill(bestPriority, Integer.MIN_VALUE);
        for (Candidate<L> target : targets) {
            for (int rank = target.filterRank(); rank < bestPriority.length; rank++)
                bestPriority[rank] = Math.max(bestPriority[rank], target.priority());
        }
        for (Candidate<L> source : sources) {
            if (bestPriority[source.filterRank()] <= source.priority())
                continue;
            if (!budget.tryUse())
                return Optional.empty();
            // What other jobs reserved here and what is held back here both stay: only what the live inventory gives
            // beyond them may move.
            long reserved = input.reservations().reservedStock(source.location(), key)
                    + keep.getOrDefault(source.location(), 0L);
            long live = input.liveExtract().simulateExtract(source.location(), key,
                    CapacityMath.toIntClamped(limit + reserved));
            int amount = (int) Math.max(0L, Math.min(limit, live - reserved));
            if (amount < 1)
                continue;
            // The targets better for this source, with the trip it really has: what it gives, and the travel from here.
            RackPosition sourcePos = position(source.location());
            List<Candidate<L>> better = new ArrayList<>();
            for (Candidate<L> target : targets) {
                if (!RelocationRule.isBetter(source.priority(), source.filterRank(), target.priority(),
                        target.filterRank()))
                    continue;
                RackPosition pos = position(target.location());
                long travel = TravelTimeModel.add(source.travelTicks(), input.travel().travelTicks(sourcePos.branch(),
                        sourcePos.x(), sourcePos.y(), pos.branch(), pos.x(), pos.y()));
                better.add(new Candidate<>(target.location(), target.kind(), target.rankClass(), target.filterRank(),
                        target.consolidates(), target.compatible(), target.priority(), travel, target.order(), amount,
                        target.held()));
            }
            better.sort(RANKING);
            Optional<Selection<L>> selection = tryInsert(input, better, key, budget, false);
            if (selection.isPresent()) {
                TransportJob<K, L> job = TransportJob.relocate(newId(), source.location(),
                        selection.get().location(), key, selection.get().amount());
                return Optional.of(new PlannedJob<>(job, tripTicks(input, job)));
            }
            if (budget.exhausted)
                return Optional.empty();
        }
        // Searched to the end with calls to spare: the reason is decided from the sources it searched (issue #53).
        why[0] = whyNothingBetter(input, key, sources);
        return Optional.empty();
    }


    // --- merge (issue #57, ADR-088) ---------------------------------------------------------------------------------

    /** A storage place that could be a key's home or one of its sources, with what the merge ranks it by. */
    private record Place<L>(L location, long count, int priority, int filterRank, int order) {
    }

    /**
     * One merge need: a trip of its key from one place into the key's <b>home</b> ({@link ItemHome}) that works toward
     * emptying the source place completely, the smallest holder first.
     * <ol>
     * <li><b>The home</b> is chosen among the places holding the key and the places whose store filter names it
     * ({@link FilterMatch#DEDICATED}): a dedicated place first, then the highest priority, then the most held, then the
     * lower index ({@link ItemHome#pick}). It is chosen over <i>all</i> of them, reachable or not, so the home never
     * wanders to another place just because the first was out of reach: an unreachable home ends the item as
     * {@link RelocationReason#NOT_REACHABLE}. Places {@link PlannerInput#relocateTarget()} and
     * {@link PlannerInput#storeExcluded()} keep out (fluid bays, package mode) are neither home nor source.</li>
     * <li><b>Sources</b> are the other holders, smallest first. One is eligible when nothing of it is spoken for or
     * held back, when the home is no lower in priority and no worse a match ({@link RelocationRule#isMergeTarget}), and
     * when everything it holds fits the home's room right now (the estimate less the room other jobs reserved), so a
     * source is not started towards a full home.</li>
     * <li>The first eligible source costs one live extract and one live insert, <b>only</b> into the home; a trip carries
     * at most the carry limit, so a large source takes several trips and stays the smallest holder meanwhile.</li>
     * </ol>
     * The home only grows and the sources only shrink, so the number of places holding the key falls with every
     * emptied source and the merge ends, with any number of cranes.
     */
    private Optional<PlannedJob<K, L>> planMerge(PlannerInput<K, L> input, PlannerInput.RelocateNeed<K> need,
            Budget budget, RelocationReason[] why) {
        K key = need.key();
        int limit = limit(need.movable(), input.carryLimit().applyAsInt(key));
        if (limit < 1) {
            why[0] = RelocationReason.SPOKEN_FOR;
            return Optional.empty();
        }
        List<L> all = input.storageLocations();
        Map<L, Integer> indexOf = new HashMap<>();
        for (int at = 0; at < all.size(); at++)
            indexOf.putIfAbsent(all.get(at), at);
        int beyond = all.size();
        boolean anyHeld = false;
        List<Place<L>> places = new ArrayList<>();
        Set<L> seen = new HashSet<>();
        for (LocationCount<L> entry : input.stock().locationsOf(key)) {
            L location = entry.location();
            if (entry.count() <= 0)
                continue;
            anyHeld = true;
            if (!input.relocateTarget().test(location, key) || input.storeExcluded().test(location, key))
                continue;
            FilterMatch filter = Objects.requireNonNull(input.storeFilter().apply(location, key), "storeFilter result");
            seen.add(location);
            Integer at = indexOf.get(location);
            places.add(new Place<>(location, entry.count(), input.storePriority().applyAsInt(location),
                    filter.storeRank(), at != null ? at : beyond++));
        }
        if (!anyHeld) {
            why[0] = RelocationReason.NONE_IN_STOCK;
            return Optional.empty();
        }
        // Rule 1 of the home: a place whose filter names the key is its home, empty or not.
        for (L location : all) {
            if (seen.contains(location) || !input.relocateTarget().test(location, key)
                    || input.storeExcluded().test(location, key))
                continue;
            if (Objects.requireNonNull(input.storeFilter().apply(location, key), "storeFilter result")
                    == FilterMatch.DEDICATED)
                places.add(new Place<>(location, 0L, input.storePriority().applyAsInt(location),
                        FilterMatch.DEDICATED.storeRank(), indexOf.get(location)));
        }
        int dedicatedRank = FilterMatch.DEDICATED.storeRank();
        int plainRank = FilterMatch.UNFILTERED.storeRank();
        boolean anyDedicated = places.stream().anyMatch(place -> place.filterRank() == dedicatedRank);
        Map<Integer, Place<L>> byOrder = new HashMap<>();
        List<ItemHome.Holder> candidates = new ArrayList<>();
        for (Place<L> place : places) {
            // A place that rejects the key (re-dedicated to something else) is never its home; with a dedicated place
            // around, only dedicated places are.
            if (place.filterRank() > plainRank || (anyDedicated && place.filterRank() != dedicatedRank))
                continue;
            byOrder.put(place.order(), place);
            // What is under way counts: room another crane reserved for the key here is as good as held, stock it is
            // carrying away is gone, so the home does not flip while a trip towards it is in the air (review fix).
            long underWay = input.reservations().reservedCapacity(place.location(), key)
                    - input.reservations().reservedStock(place.location(), key);
            candidates.add(new ItemHome.Holder(place.priority(), Math.max(0L, place.count() + underWay),
                    place.order()));
        }
        Optional<ItemHome.Holder> picked = ItemHome.pick(candidates);
        if (picked.isEmpty()) {
            why[0] = RelocationReason.HOME_WORSE;
            return Optional.empty();
        }
        Place<L> home = byOrder.get(picked.get().order());
        if (!input.available().test(home.location())) {
            why[0] = RelocationReason.NOT_REACHABLE;
            return Optional.empty();
        }
        List<Place<L>> sources = new ArrayList<>();
        for (Place<L> place : places) {
            if (place.count() > 0 && !place.location().equals(home.location()))
                sources.add(place);
        }
        if (sources.isEmpty()) {
            why[0] = RelocationReason.ALREADY_ONE_PLACE;
            return Optional.empty();
        }
        // What is spoken for stays where a retrieve takes it from, in the worst places first (#47): a source holding
        // some of it cannot be emptied, so it is no source.
        Map<L, Long> keep = new HashMap<>();
        long held = need.heldBack();
        if (held > 0) {
            List<Place<L>> worstFirst = new ArrayList<>(sources);
            if (home.count() > 0)
                worstFirst.add(home);
            worstFirst.sort(Comparator.comparingInt((Place<L> place) -> place.priority())
                    .thenComparingInt(Place::order));
            for (Place<L> place : worstFirst) {
                if (held <= 0)
                    break;
                long free = Math.max(0L, place.count() - input.reservations().reservedStock(place.location(), key));
                long kept = Math.min(held, free);
                keep.put(place.location(), kept);
                held -= kept;
            }
        }
        sources.sort(Comparator.comparingLong((Place<L> place) -> place.count()).thenComparingInt(Place::order));
        long estimate = input.insertEstimate().estimateInsertable(home.location(), key);
        long homeRoom = estimate == UNKNOWN_CAPACITY ? Long.MAX_VALUE
                : estimate - input.reservations().reservedCapacity(home.location());
        boolean full = false;
        boolean worse = false;
        boolean spoken = false;
        for (Place<L> source : sources) {
            if (!input.available().test(source.location()) || input.extractRefused().test(source.location(), key))
                continue;
            long reserved = input.reservations().reservedStock(source.location(), key);
            long free = source.count() - reserved;
            if (free <= 0 || keep.getOrDefault(source.location(), 0L) > 0) {
                spoken = true;
                continue;
            }
            if (!RelocationRule.isMergeTarget(source.priority(), source.filterRank(), home.priority(),
                    home.filterRank())) {
                worse = true;
                continue;
            }
            if (free > homeRoom) {
                full = true;
                continue;
            }
            if (!budget.tryUse())
                return Optional.empty();
            long live = input.liveExtract().simulateExtract(source.location(), key,
                    CapacityMath.toIntClamped(limit + reserved));
            int amount = (int) Math.max(0L, Math.min(limit, live - reserved));
            if (amount < 1) {
                spoken = true;
                continue;
            }
            Optional<Selection<L>> selection = tryInsert(input, List.of(new Candidate<>(home.location(),
                    LocationKind.STORAGE, CLASS_STORAGE, home.filterRank(), true, true, home.priority(), 0L,
                    home.order(), amount, home.count())), key, budget, false);
            if (selection.isPresent()) {
                TransportJob<K, L> job = TransportJob.relocate(newId(), source.location(), home.location(), key,
                        selection.get().amount());
                return Optional.of(new PlannedJob<>(job, tripTicks(input, job)));
            }
            if (budget.exhausted)
                return Optional.empty();
            full = true; // the home refuses live: no other source fits it either
            break;
        }
        why[0] = full ? RelocationReason.HOME_FULL : worse ? RelocationReason.HOME_WORSE
                : spoken ? RelocationReason.SPOKEN_FOR : RelocationReason.NOT_REACHABLE;
        return Optional.empty();
    }
    /**
     * Why no storage location is a better place for {@code key} than any of {@code sources} (issue #53, ADR-087), asked
     * once a relocation search has ended with nothing found. It reads the same facts the search ranked by — priority,
     * store filter, package mode's {@link PlannerInput#storeExcluded()}, the targets {@link PlannerInput#relocateTarget()}
     * keeps out — over every storage location, and makes no live call and spends no budget; it runs only for a search that ended empty, as one more walk of the
     * size of the {@link #collectStorage} walk that search already made (while another crane is busy such a need may be
     * searched again at the next dispatch, and so may this).
     * <ul>
     * <li>No available location above the lowest source priority, but an unavailable one (unloaded chunk, broken rail):
     * {@link RelocationReason#NOT_REACHABLE} (review fix).</li>
     * <li>No location above it at all: {@link RelocationReason#SAME_PRIORITY} when every location has that one priority
     * (the default, 0 everywhere), {@link RelocationReason#NO_HIGHER_PRIORITY} otherwise.</li>
     * <li>Higher available locations exist and one of them would be better for some source by {@link RelocationRule} —
     * or would be but for holding another item type ({@link FilterMatch#TAKEN_BY_OTHER_TYPE}, ranked as the plain
     * {@link FilterMatch#ALLOWED} it would be when empty, review fix): {@link RelocationReason#NO_ROOM_HIGHER}, since only
     * room was missing.</li>
     * <li>Otherwise every higher available location's filter rejects the key or fits it worse, or package mode keeps the
     * key out of it: {@link RelocationReason#FILTER_DOES_NOT_FIT}.</li>
     * </ul>
     */
    private RelocationReason whyNothingBetter(PlannerInput<K, L> input, K key, List<Candidate<L>> sources) {
        int lowest = Integer.MAX_VALUE;
        for (Candidate<L> source : sources)
            lowest = Math.min(lowest, source.priority());
        boolean higher = false;
        boolean higherUnavailable = false;
        boolean differing = false;
        Set<L> available = new HashSet<>(input.available().available(input.storageLocations()).locations());
        for (L location : input.storageLocations()) {
            if (!input.relocateTarget().test(location, key))
                continue;
            int priority = input.storePriority().applyAsInt(location);
            differing |= priority != lowest;
            if (priority <= lowest)
                continue;
            if (!available.contains(location)) {
                higherUnavailable = true;
                continue;
            }
            higher = true;
            // Package mode: a place this key may never go to is higher but no fit (review fix).
            if (input.storeExcluded().test(location, key))
                continue;
            FilterMatch filter = Objects.requireNonNull(input.storeFilter().apply(location, key), "storeFilter result");
            // A one-type place holding another item would take the key as a plain place once empty: better only if
            // that plain rank beats a source's (a dedicated source is never better off there, review fix).
            int rank = filter == FilterMatch.TAKEN_BY_OTHER_TYPE ? FilterMatch.ALLOWED.storeRank() : filter.storeRank();
            if (filter != FilterMatch.TAKEN_BY_OTHER_TYPE && !filter.allowsStoring())
                continue;
            for (Candidate<L> source : sources) {
                if (RelocationRule.isBetter(source.priority(), source.filterRank(), priority, rank))
                    return RelocationReason.NO_ROOM_HIGHER;
            }
        }
        if (!higher)
            return higherUnavailable ? RelocationReason.NOT_REACHABLE
                    : differing ? RelocationReason.NO_HIGHER_PRIORITY : RelocationReason.SAME_PRIORITY;
        return RelocationReason.FILTER_DOES_NOT_FIT;
    }

    // --- target selection ----------------------------------------------------------------------------------------

    /**
     * The store plan's <b>one</b> ranking (M17, issue #12): the aisle's accepting warehouse ports and its storage
     * locations in a single candidate list, ranked by {@link #RANKING} and tried in that order with the existing live
     * fall-through. A diversion port therefore outranks every location, an overflow port loses to every location that may
     * take the item, and ports among themselves rank by filter, then strength, then travel time, then index order.
     * <p>
     * The two limits are separate on purpose, and this is the crux of the M15 interaction: {@code portLimit} is what one
     * trip can carry, {@code storageLimit} is that bounded by the stock rule's headroom. A key at its maximum passes
     * {@code storageLimit == 0}, which contributes <b>no storage candidate at all</b> — no estimate, no live call and no
     * remembered refusal, exactly as before M17 — and still reaches the ports, which is the whole reason an overflow
     * exists.
     *
     * @param portLimit    the amount a port candidate may take (0 for none)
     * @param storageLimit the amount a storage candidate may take (0 for none, e.g. a key at its maximum)
     */
    private Optional<Selection<L>> selectStoreTarget(PlannerInput<K, L> input, K key, int portLimit, int storageLimit,
            @Nullable L excluded, int fromBranch, double fromX, double fromY, long baseTravel, Budget budget,
            @Nullable StoreSurvey survey) {
        List<Candidate<L>> candidates = new ArrayList<>();
        // At a stock rule's maximum (storageLimit 0) no storage location is a candidate, so no bay is passed over.
        collectPorts(input, candidates, key, portLimit, excluded, fromBranch, fromX, fromY, baseTravel,
                storageLimit > 0, survey);
        collectStorage(input, candidates, key, storageLimit, excluded, fromBranch, fromX, fromY, baseTravel, false,
                survey, Integer.MIN_VALUE, false);
        candidates.sort(RANKING);
        return tryInsert(input, candidates, key, budget, false);
    }

    /**
     * Storage locations that accept {@code key}, ranked by their store filter ({@link FilterMatch#storeRank()}), then
     * consolidation, then item-type compatibility, then the location's storage priority (M16), then {@code baseTravel} +
     * travel from {@code (fromX, fromY)}. Every path that <b>stores into a location</b> goes through here (the store plan
     * through {@link #selectStoreTarget} and both reroutes into storage), so the store filter and the priority are each
     * honoured exactly once, in one place. Taking out of storage reads the priority the other way round, lowest first
     * ({@link #SOURCE_RANKING}, issue #47, ADR-078).
     *
     * @param allowRejected rank locations whose filter rejects {@code key} last instead of dropping them. Only the
     *                      {@code RETRIEVE} reroute passes {@code true}: it puts items back that already left the
     *                      warehouse, so it must be able to return them to the location they came from even after that
     *                      location was re-dedicated (§8)
     * @param survey        collects why locations were skipped, for {@link NoJobReason#NO_MATCHING_FILTER}; may be null
     */
    private Optional<Selection<L>> selectStorage(PlannerInput<K, L> input, K key, int limit, @Nullable L excluded,
            int fromBranch, double fromX, double fromY, long baseTravel, Budget budget, boolean allowRejected,
            @Nullable StoreSurvey survey, boolean wholeCarry) {
        List<Candidate<L>> candidates = new ArrayList<>();
        collectStorage(input, candidates, key, limit, excluded, fromBranch, fromX, fromY, baseTravel, allowRejected,
                survey, Integer.MIN_VALUE, false);
        candidates.sort(RANKING);
        return tryInsert(input, candidates, key, budget, wholeCarry);
    }

    /**
     * The storage locations a {@code RELOCATE} reroute may put its items into (issue #46): {@link #selectStorage} with
     * advisory filters and the whole carry, minus the locations {@link PlannerInput#relocateTarget()} keeps out of every
     * relocation (a fluid bay).
     */
    private Optional<Selection<L>> selectRelocationStorage(PlannerInput<K, L> input, K key, int limit,
            @Nullable L excluded, int fromBranch, double fromX, double fromY, Budget budget) {
        List<Candidate<L>> candidates = new ArrayList<>();
        collectStorage(input, candidates, key, limit, excluded, fromBranch, fromX, fromY, 0L, true, null,
                Integer.MIN_VALUE, false);
        candidates.removeIf(candidate -> !input.relocateTarget().test(candidate.location(), key));
        candidates.sort(RANKING);
        return tryInsert(input, candidates, key, budget, true);
    }

    /**
     * The output stations of {@code outputs} that are <b>not</b> accepting warehouse ports (M17, issue #12). The last
     * resort of a retrieve reroute is "another output station that did not ask for these items", and an accepting port
     * must never be that station: only items the warehouse chose not to store may leave through a port, so a player can
     * reason that what comes out of one is surplus. Returns {@code outputs} itself while there are no ports, so an aisle
     * without them reroutes exactly as it did before M17.
     * <p>
     * <b>Defensive</b> for the production content layer, which already keeps accepting ports out of
     * {@link PlannerInput#outputs()} ({@code CraneDispatch#rerouteOutputs}, so that a port which is currently gated shut
     * is not a retrieve-reroute target either — a rule this method cannot express, because it only sees the ports that
     * are gated open). It stays because it is the one place the rule is written inside the planner, and because an input
     * built with a port in both lists must not export a retrieve's leftovers.
     */
    private static <K, L> List<L> withoutPorts(PlannerInput<K, L> input, List<L> outputs) {
        if (input.ports().isEmpty())
            return outputs;
        List<L> result = new ArrayList<>(outputs.size());
        for (L output : outputs) {
            if (!input.ports().contains(output))
                result.add(output);
        }
        return result;
    }

    /** Accepting warehouse ports alone, for the last resort of a store reroute (§8, M17). */
    private Optional<Selection<L>> selectPorts(PlannerInput<K, L> input, K key, int limit, @Nullable L excluded,
            int fromBranch, double fromX, double fromY, Budget budget, boolean wholeCarry) {
        List<Candidate<L>> candidates = new ArrayList<>();
        collectPorts(input, candidates, key, limit, excluded, fromBranch, fromX, fromY, 0L, false, null);
        candidates.sort(RANKING);
        return tryInsert(input, candidates, key, budget, wholeCarry);
    }

    /**
     * Adds the storage candidates for {@code key} to {@code candidates}; see {@link #selectStorage}.
     *
     * @param minPriorityExclusive only locations whose storage priority is <b>above</b> this are added: the lowest
     *                             source priority of a relocation (issue #46), {@link Integer#MIN_VALUE} for every other
     *                             caller, which no priority is at or below
     * @param drainingOnly         {@code false}: leave out the locations {@link PlannerInput#keptAsItem()} names.
     *                             {@code true}: add only those, the second step of {@link #planReroute}
     */
    private void collectStorage(PlannerInput<K, L> input, List<Candidate<L>> candidates, K key, int limit,
            @Nullable L excluded, int fromBranch, double fromX, double fromY, long baseTravel, boolean allowRejected,
            @Nullable StoreSurvey survey, int minPriorityExclusive, boolean drainingOnly) {
        if (limit < 1)
            return;
        // The available storage locations, derived once for the whole pass rather than per (station x item type)
        // (M22, issue #2): availability is the most expensive question about a location and nothing can change it
        // while the planner ranks. Each kept location keeps the index it has in the full list, which is the last
        // ranking key, so filtering cannot reorder two candidates that are otherwise equal.
        LocationAvailability.Available<L> reachable = input.available().available(input.storageLocations());
        if (reachable.anySkipped())
            note(survey, false); // one note is one flag: the survey counts kinds of skip, never skips
        List<L> locations = reachable.locations();
        for (int at = 0; at < locations.size(); at++) {
            L location = locations.get(at);
            int rank = reachable.rankOf(at);
            if (location.equals(excluded)) {
                note(survey, false);
                continue;
            }
            // Cheapest test first: a remembered refusal is two hash lookups, a filter evaluation walks the filter's
            // rules. Both decide before the capacity estimate and before any live call, so a location that could never
            // take this item costs neither a live simulation from the budget nor a remembered refusal (ADR-021).
            if (input.insertRefused().test(location, key)) {
                note(survey, false);
                continue;
            }
            // Package mode (issue #40, E3): a place that is no target for this key. The store plan and the relocation
            // plan drop it; a reroute that puts back items which already left the warehouse (allowRejected) ranks it
            // last, like a rejecting filter, so a box can always go back into the empty plain bay it came from and the
            // crane never holds it for ever (review fix, 2026-11-22). Asked before the filter, so a dropped place costs
            // no evaluation either.
            boolean packageExcluded = input.storeExcluded().test(location, key);
            if (packageExcluded && !allowRejected) {
                noteExcluded(survey);
                continue;
            }
            FilterMatch filter = packageExcluded ? FilterMatch.REJECTED
                    : Objects.requireNonNull(input.storeFilter().apply(location, key), "storeFilter result");
            if (!filter.allowsStoring() && !allowRejected) {
                if (filter == FilterMatch.TAKEN_BY_OTHER_TYPE)
                    noteTypeTaken(survey);
                else
                    note(survey, true);
                continue;
            }
            // A location that would turn the item into its contents while something waits for the item (ADR-089
            // amendment). Dropped even where a rejecting filter is only advisory: such a location is offered only by
            // the pass that asks for nothing else (planReroute's second step). Noted only when it would have taken the
            // key, so a bay of another fluid never claims to be the reason.
            boolean draining = input.keptAsItem().test(location, key);
            if (draining != drainingOnly) {
                if (draining && filter.allowsStoring())
                    noteAwaited(survey);
                continue;
            }
            // A pre-filter, never a verdict: the estimate is an upper bound and answers UNKNOWN_CAPACITY when the
            // snapshot cannot bound the location at all, so a location it cannot judge is ranked and decided by the
            // live simulate below rather than excluded for the world's life (CapacityMath, "the one count the numbers
            // cannot decide").
            long estimate = input.insertEstimate().estimateInsertable(location, key);
            if (estimate - input.reservations().reservedCapacity(location) <= 0) {
                note(survey, false);
                continue;
            }
            // Already holding the key, per index or per ledger (issue #51): room another job reserved here for this key
            // is the key on its way in. With several cranes a second store is planned while the first is still carrying
            // into an empty location the index shows empty until the delivery (the index is refreshed right after it),
            // and without this the two would open two locations for one item. Room reserved for another key attracts
            // nothing. With one crane no job is in flight while one is planned, so nothing changes there.
            // A fluid bay holds no items of any key: what it holds of the fluid inside this container, stored or on its
            // way, is what it holds (issue #60). It is 0 at every other location.
            long held = Math.max(input.stock().countAt(key, location),
                    input.heldAsContents().applyAsLong(location, key));
            boolean consolidates = held > 0 || input.reservations().reservedCapacity(location, key) > 0;
            // Nothing of another item type (per index): item types are not mixed while such locations are free.
            boolean compatible = consolidates || holdsOnlyTypeOf(input, location, key);
            // The one place a storage priority is read when storing (M16), and only once the location may take the item
            // at all: it decides among the locations the rules above left equal, and never against them.
            int priority = input.storePriority().applyAsInt(location);
            // Only a relocation passes a floor (issue #46): no location at or below the lowest source can be better
            // than any source, so it is not ranked at all. Every other caller passes Integer.MIN_VALUE.
            if (priority <= minPriorityExclusive)
                continue;
            RackPosition pos = position(location);
            long travel = TravelTimeModel.add(baseTravel,
                    input.travel().travelTicks(fromBranch, fromX, fromY, pos.branch(), pos.x(), pos.y()));
            candidates.add(new Candidate<>(location, LocationKind.STORAGE, CLASS_STORAGE, filter.storeRank(),
                    consolidates, compatible, priority, travel, rank, limit, held));
            if (survey != null)
                survey.storageRanked = true;
        }
    }

    /**
     * Adds the accepting warehouse ports for {@code key} to {@code candidates} (M17, issue #12). Their class comes from
     * the <b>sign</b> of {@link PlannerInput#portRank()} and their ranking strength from its magnitude, so one signed
     * number carries both.
     * <p>
     * What a port candidate deliberately does <b>not</b> consult:
     * <ul>
     * <li>the <b>capacity estimate</b> — a station buffer has no index snapshot, so the estimate could only answer
     * "unknown"; the reservation is subtracted by {@link #tryInsert} as for every candidate;</li>
     * <li>the <b>refusal memory</b>, which stays storage-only: a port has no snapshot round robin that would forget an
     * entry, so a remembered refusal would ignore it long after a funnel emptied it. The cost is therefore one live call
     * per offered port per key per run, and {@value #MAX_PORT_CANDIDATES} of them at most: with more gated-open ports
     * than that the candidates are ranked here and only the best are offered, so no rack wall of ports can spend the
     * budget a storage location needs ({@link #MAX_PORT_CANDIDATES});</li>
     * <li>{@link PlannerInput#storeHeadroom()} — a port is not storage, and a maximum is exactly what makes an overflow
     * necessary;</li>
     * <li>{@link PlannerInput#storePriority()} — that is a property of a storage <i>location</i> (ADR-028); a port's
     * strength travels in its own rank.</li>
     * </ul>
     * A port's <b>filter is hard</b> everywhere, including the reroute path: an unfiltered port takes anything, a
     * filtered one only its item, and a rejected one is dropped before any live call, so a rack wall of filtered ports
     * can no more eat the live-simulation budget than a partitioned warehouse can (ADR-021).
     * <p>
     * <b>No overflow for a container a bay is passed over for, while it waits at its source</b> (ADR-089 amendment): a
     * storage location outranks every overflow, so leaving a bay out because the key is awaited as an item would hand
     * the awaited item out of the warehouse. While a location {@link #keptFromABay} finds exists, the store plan makes
     * no overflow port a candidate, and the container stays where it is. A diversion outranks every storage location
     * anyway and is offered as ever. A reroute is different: its items are in the crane already, and it asks the ports
     * only after the bays ({@link #planReroute}).
     *
     * @param holdBackOverflow whether this is a planning pass with storage locations among its candidates, so an
     *                         overflow must not overtake a bay that was left out
     */
    private void collectPorts(PlannerInput<K, L> input, List<Candidate<L>> candidates, K key, int limit,
            @Nullable L excluded, int fromBranch, double fromX, double fromY, long baseTravel,
            boolean holdBackOverflow, @Nullable StoreSurvey survey) {
        if (limit < 1 || input.ports().isEmpty())
            return;
        // Collected apart from the caller's list so the cap can be applied by rank; merged unsorted when it does not bite,
        // which makes an aisle with at most MAX_PORT_CANDIDATES accepting ports the same function it was.
        List<Candidate<L>> ports = new ArrayList<>();
        int order = 0;
        Boolean overflowShut = null; // asked once, and only when an overflow would be a candidate
        for (L port : input.ports()) {
            int rank = order++;
            int portRank = input.portRank().applyAsInt(port);
            // A list and a rank function that disagree must never export anything: rank 0 is "this is no accepting
            // port", which is also what a content layer that could not read a port's policy answers.
            if (portRank == NOT_A_PORT || port.equals(excluded) || !input.available().test(port))
                continue;
            FilterMatch filter = Objects.requireNonNull(input.storeFilter().apply(port, key), "storeFilter result");
            if (!filter.allowsStoring())
                continue;
            if (holdBackOverflow && portRank < NOT_A_PORT) {
                if (overflowShut == null)
                    overflowShut = keptFromABay(input, key);
                if (overflowShut) {
                    noteAwaited(survey);
                    continue;
                }
            }
            RackPosition pos = position(port);
            long travel = TravelTimeModel.add(baseTravel,
                    input.travel().travelTicks(fromBranch, fromX, fromY, pos.branch(), pos.x(), pos.y()));
            ports.add(new Candidate<>(port, LocationKind.OUTPUT,
                    portRank > NOT_A_PORT ? CLASS_DIVERSION : CLASS_OVERFLOW, filter.storeRank(), false, false,
                    portStrength(portRank), travel, rank, limit));
            if (survey != null)
                survey.portRanked = true;
        }
        if (ports.size() <= MAX_PORT_CANDIDATES) {
            candidates.addAll(ports);
            return;
        }
        // More gated-open ports than one run may live-test: the same comparator the caller uses decides which survive, so
        // the cap drops the weakest ports and never the port the ranking wanted.
        ports.sort(RANKING);
        candidates.addAll(ports.subList(0, MAX_PORT_CANDIDATES));
    }

    /**
     * Whether an available storage location is left out only because it would not keep {@code key} as an item
     * ({@link PlannerInput#keptAsItem()}) while its filter would take it. Whatever its room is.
     */
    private static <K, L> boolean keptFromABay(PlannerInput<K, L> input, K key) {
        for (L location : input.available().available(input.storageLocations()).locations()) {
            if (input.keptAsItem().test(location, key) && !input.storeExcluded().test(location, key)
                    && input.storeFilter().apply(location, key).allowsStoring())
                return true;
        }
        return false;
    }

    /**
     * The ranking strength of a port rank: its magnitude minus one, so the weakest overflow ({@code -1}) and the weakest
     * diversion ({@code +1}) both rank 0 among their own class. Computed in {@code long} so a rank of
     * {@link Integer#MIN_VALUE} from a broken caller cannot overflow.
     */
    private static int portStrength(int portRank) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, Math.abs((long) portRank) - 1L));
    }

    /** A location skipped because the key is awaited as an item and the location would not keep it as one. */
    private static void noteAwaited(@Nullable StoreSurvey survey) {
        if (survey != null)
            survey.awaited = true;
    }

    /** Package mode (issue #40, E3): a location skipped only because it is an empty bay without a Package Filter. */
    private static void noteExcluded(@Nullable StoreSurvey survey) {
        if (survey != null)
            survey.packageExcluded = true;
    }

    /** A location skipped only because another item type holds it (issue #53, {@link FilterMatch#TAKEN_BY_OTHER_TYPE}). */
    private static void noteTypeTaken(@Nullable StoreSurvey survey) {
        if (survey != null)
            survey.typeTaken = true;
    }

    private static void note(@Nullable StoreSurvey survey, boolean filterRejected) {
        if (survey == null)
            return;
        if (filterRejected)
            survey.filterRejected = true;
        else
            survey.otherSkip = true;
    }

    /** Stations of one {@code kind} ranked by travel time from the crane. */
    private Optional<Selection<L>> selectStation(PlannerInput<K, L> input, List<L> stations, LocationKind kind, K key,
            int limit, @Nullable L excluded, Budget budget, boolean wholeCarry) {
        List<Candidate<L>> candidates = new ArrayList<>();
        int order = 0;
        for (L location : stations) {
            int rank = order++;
            if (location.equals(excluded) || !input.available().test(location))
                continue;
            RackPosition pos = position(location);
            long travel = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(),
                    pos.branch(), pos.x(), pos.y());
            // A station is no storage location: it has no store filter, no storage priority (M16) and no class of its
            // own (M17) — a station fallback is reached only when nothing else took the items.
            candidates.add(new Candidate<>(location, kind, CLASS_STORAGE, NEUTRAL_FILTER_RANK, false, false,
                    NEUTRAL_PRIORITY, travel, rank, limit));
        }
        candidates.sort(RANKING);
        return tryInsert(input, candidates, key, budget, wholeCarry);
    }

    /**
     * The first candidate that really accepts something in a live simulation, and how much of its {@code limit} it took.
     *
     * @param wholeCarry the caller must place its whole amount at one location, so a candidate that takes a carry
     *                   {@linkplain PlannerInput#allOrNothing() whole or not at all} is <b>skipped</b> unless it takes
     *                   all of it. True only on a reroute, where the amount is already in the handling head and cannot
     *                   be made smaller: offering such a location part of a carry means the crane arrives, is refused
     *                   and is rerouted to the next one — which, with two of them, never ends (M30 review fix,
     *                   issue #21). A location that accepts partially, which is every ordinary inventory, is
     *                   unaffected: its leftovers are rerouted again after the drop ({@link RerouteTarget#amount()})
     */
    private Optional<Selection<L>> tryInsert(PlannerInput<K, L> input, List<Candidate<L>> candidates, K key,
            Budget budget, boolean wholeCarry) {
        for (Candidate<L> candidate : candidates) {
            if (!budget.tryUse())
                return Optional.empty();
            int limit = candidate.limit();
            long reserved = input.reservations().reservedCapacity(candidate.location());
            int ask = CapacityMath.toIntClamped(limit + reserved);
            long live = input.liveInsert().simulateInsert(candidate.location(), key, ask);
            long amount = Math.min(limit, live - reserved);
            if (amount <= 0)
                continue;
            if (wholeCarry && amount < limit && input.allOrNothing().test(candidate.location()))
                continue; // it would take none of it on arrival; the next candidate may take all of it
            return Optional.of(new Selection<>(candidate.location(), candidate.kind(), (int) amount,
                    candidate.travelTicks()));
        }
        return Optional.empty();
    }

    // --- helpers -------------------------------------------------------------------------------------------------

    /** Whether {@code location} holds no item of another type than {@code key} (true for an empty location). */
    private static <K, L> boolean holdsOnlyTypeOf(PlannerInput<K, L> input, L location, K key) {
        Object type = input.itemType().apply(key);
        for (K stored : input.stock().countsAt(location).keySet()) {
            if (!Objects.equals(type, input.itemType().apply(stored)))
                return false;
        }
        return true;
    }

    /**
     * The job's estimated ticks from the crane's position: travel to the source, a stop there with the source kind's
     * arm stroke, travel to the target and a stop there with the target kind's stroke (ADR-072).
     */
    private long tripTicks(PlannerInput<K, L> input, TransportJob<K, L> job) {
        RackPosition from = position(job.source());
        RackPosition to = position(job.target());
        long total = input.travel().travelTicks(input.craneBranch(), input.craneX(), input.craneY(), from.branch(),
                from.x(), from.y());
        total = TravelTimeModel.add(total,
                TravelTimeModel.stopTicks(input.speeds(), input.transferTicks(), job.sourceKind().armStroke()));
        total = TravelTimeModel.add(total,
                input.travel().travelTicks(from.branch(), from.x(), from.y(), to.branch(), to.x(), to.y()));
        return TravelTimeModel.add(total,
                TravelTimeModel.stopTicks(input.speeds(), input.transferTicks(), job.targetKind().armStroke()));
    }

    /**
     * A fill trip's estimated ticks (M31): {@link #tripTicks} to the bay, then the leg on to {@code station} and a stop
     * there with an output's arm stroke (ADR-072).
     */
    private long fillTripTicks(PlannerInput<K, L> input, TransportJob<K, L> job, L station) {
        RackPosition bay = position(job.target());
        RackPosition to = position(station);
        long total = TravelTimeModel.add(tripTicks(input, job),
                input.travel().travelTicks(bay.branch(), bay.x(), bay.y(), to.branch(), to.x(), to.y()));
        return TravelTimeModel.add(total,
                TravelTimeModel.stopTicks(input.speeds(), input.transferTicks(), LocationKind.OUTPUT.armStroke()));
    }

    private RackPosition position(L location) {
        return Objects.requireNonNull(positions.apply(location), "no rack position for " + location);
    }

    private UUID newId() {
        return Objects.requireNonNull(idFactory.get(), "id factory returned null");
    }

    private static int limit(long available, int carryLimit) {
        return (int) Math.max(0L, Math.min(available, carryLimit));
    }

    /**
     * A ranked candidate location.
     *
     * @param kind         what it is, which the store plan needs to tell a storage location from an accepting warehouse
     *                     port and a reroute needs for its {@link RerouteTarget} (M17)
     * @param rankClass    where the items go at all, the first sort key (M17): {@link #CLASS_DIVERSION},
     *                     {@link #CLASS_STORAGE} or {@link #CLASS_OVERFLOW}. Every path that does not store passes
     *                     {@link #CLASS_STORAGE} literally, so the key answers 0 for every pair there
     * @param filterRank   {@link FilterMatch#storeRank()} of its store filter (storage locations and ports);
     *                     {@link #NEUTRAL_FILTER_RANK} where no filter applies (stations, retrieve sources)
     * @param consolidates already holds the item key, or has room reserved for it by another job (storage only, issue
     *                     #51)
     * @param compatible   holds nothing or only items of the key's type per index (storage only)
     * @param priority     the storage priority a player gave the location, higher first when storing (M16) and lowest
     *                     first for a retrieve source (issue #47, {@link #SOURCE_RANKING}), or an accepting port's
     *                     strength (M17); {@link #NEUTRAL_PRIORITY} where neither applies (stations)
     * @param limit        the most items this candidate may take, which differs between a port and a storage location
     *                     whenever a stock rule's maximum bounds the latter (M15 × M17)
     */
    private record Candidate<L>(L location, LocationKind kind, int rankClass, int filterRank, boolean consolidates,
            boolean compatible, int priority, long travelTicks, int order, int limit, long held) {
        /** A candidate holding none of the key (everything but a storing target that already holds it). */
        Candidate(L location, LocationKind kind, int rankClass, int filterRank, boolean consolidates,
                boolean compatible, int priority, long travelTicks, int order, int limit) {
            this(location, kind, rankClass, filterRank, consolidates, compatible, priority, travelTicks, order, limit,
                    0L);
        }
    }

    /**
     * Why one input station's items fit nowhere, so {@link #plan} can tell {@link NoJobReason#WAREHOUSE_FULL} ("no
     * room", relieved by a retrieval) from {@link NoJobReason#NO_MATCHING_FILTER} ("no filter accepts them", which
     * needs an unfiltered location instead), from {@link NoJobReason#AT_MAXIMUM} ("a stock rule says the warehouse
     * holds enough of this", which is not a fault at all) and from {@link NoJobReason#PORT_FULL} ("an accepting port was
     * the only place left for them and it is full", M17). Collected over all item types of that input.
     */
    private static final class StoreSurvey {
        /** At least one storage location entered the ranking: its filter allowed the key and its estimate had room. */
        private boolean storageRanked;
        /**
         * At least one accepting warehouse port entered the ranking (M17): its filter allowed the key. Told apart from
         * {@link #storageRanked} because a run in which only ports were ranked and nothing was planned means the port is
         * full, not that the warehouse is.
         */
        private boolean portRanked;
        /** At least one location was skipped because its store filter rejects the key. */
        private boolean filterRejected;
        /**
         * At least one location was skipped only because it takes one item type at a time and holds, or awaits, another
         * one, while its filter would allow the key ({@link FilterMatch#TAKEN_BY_OTHER_TYPE}, issue #53).
         */
        private boolean typeTaken;
        /**
         * At least one item type was skipped because a stock rule left no headroom for it (M15). Set at the skip site
         * in {@link #plan}, not through {@link #note}: such a key contributes no storage candidate at all, so an input
         * holding only a capped item would otherwise report {@link NoJobReason#WAREHOUSE_FULL} while eleven empty
         * chests stand behind it.
         */
        private boolean atMaximum;
        /** At least one location was skipped for another reason (unavailable, known refusal, no estimated room). */
        private boolean otherSkip;
        /**
         * Package mode (issue #40, E3): at least one location was skipped only because it is an empty rack bay without a
         * Package Filter and the key is a box. Never set with package mode off.
         */
        private boolean packageExcluded;
        /**
         * At least one location that would have taken the key was skipped because the key is awaited as an item and
         * the location would drain it ({@link PlannerInput#keptAsItem()}).
         */
        private boolean awaited;
        /**
         * Collect only (M18, issue #13): at least one item type in the machine behind a collecting port was skipped
         * before any storage candidate was looked at — the port's own filter rejects it, or the live extract handed
         * nothing out. Set at the skip sites in {@link #planCollect}, like {@link #atMaximum} and for the same reason:
         * such a key ranks nothing at all, so a survey without it would answer "the warehouse is full" about a machine
         * that simply has nothing ready.
         */
        private boolean collectNothingToFetch;

        /**
         * Only a run in which <b>every</b> skip was a full port, a maximum or a filter mismatch reports one of those,
         * and the more specific answer wins: a storage location that was ranked or skipped for room is a genuinely full
         * warehouse, then a full accepting port (the thing to go and fix), then a maximum (not a fault at all), then a
         * filter mismatch.
         */
        NoJobReason reason() {
            // The one thing a player cannot guess: a fluid bay would take this, and is not given it on purpose.
            if (awaited && !portRanked)
                return NoJobReason.AWAITED_AS_ITEM;
            if (storageRanked)
                return NoJobReason.WAREHOUSE_FULL;
            // Package mode: an empty bay would have taken the box but for a Package Filter, so that is the cure to name
            // rather than "full" (review fix). Never true with package mode off.
            if (packageExcluded && !portRanked)
                return NoJobReason.PACKAGE_BAY_NEEDS_FILTER;
            if (otherSkip)
                return NoJobReason.WAREHOUSE_FULL;
            if (portRanked)
                return NoJobReason.PORT_FULL;
            if (atMaximum)
                return NoJobReason.AT_MAXIMUM;
            // A place of the right kind was there but taken by another item type (issue #53): a free place, not another
            // filter, is what was missing, so this wins over a filter mismatch elsewhere.
            if (typeTaken)
                return NoJobReason.NO_LOCATION_FOR_TYPE;
            return filterRejected ? NoJobReason.NO_MATCHING_FILTER : NoJobReason.WAREHOUSE_FULL;
        }

        /**
         * The same ladder for a <b>collect</b> run (M18, issue #13), with the two ends different because a collecting
         * port is not an input station:
         * <ul>
         * <li>{@link NoJobReason#PORT_FULL} cannot happen — {@link #planCollect} only ever ranks storage locations, so
         * no port enters the ranking and a collected item can never be handed back out (the loop answer);</li>
         * <li>the <b>default</b> is {@link NoJobReason#COLLECT_SOURCE_EMPTY} instead of
         * {@link NoJobReason#WAREHOUSE_FULL}. A machine that hands out nothing is the resting state of every production
         * loop, and answering "the warehouse is full" about it would be wrong on the goggles <b>and</b> expensive: it is
         * the reason that arms the aisle's {@code fullBackoffTicks} back-off, which would then suspend storing from
         * every input station of the aisle for as long as the machine stays empty.</li>
         * </ul>
         * A genuinely full warehouse, a storage filter that accepts none of the collected items and a stock rule's
         * maximum are reported exactly as they are for an input station: those are answers about the warehouse, and the
         * items really did reach its candidates.
         */
        NoJobReason collectReason() {
            if (awaited)
                return NoJobReason.AWAITED_AS_ITEM;
            if (storageRanked || otherSkip)
                return NoJobReason.WAREHOUSE_FULL;
            if (atMaximum)
                return NoJobReason.AT_MAXIMUM;
            if (typeTaken)
                return NoJobReason.NO_LOCATION_FOR_TYPE;
            if (filterRejected)
                return NoJobReason.NO_MATCHING_FILTER;
            return NoJobReason.COLLECT_SOURCE_EMPTY;
        }
    }

    private record Selection<L>(L location, LocationKind kind, int amount, long travelTicks) {
        RerouteTarget<L> target() {
            return new RerouteTarget<>(location, kind, amount, travelTicks);
        }
    }

    private static final class Budget {
        private int left;
        private boolean exhausted;

        Budget(int size) {
            this.left = size;
        }

        boolean tryUse() {
            if (left <= 0) {
                exhausted = true;
                return false;
            }
            left--;
            return true;
        }
    }
}
