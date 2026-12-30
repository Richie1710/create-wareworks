package dev.wareworks.core.job;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.core.warehouse.LocationKind;

/**
 * One transport order for a crane ({@code docs/warehouse-system.md} §7): move up to {@link #plannedAmount()} items of
 * {@link #key()} from {@link #source()} to {@link #target()}.
 * <p>
 * Immutable; progress creates a copy with the same {@link #id()}:
 * <ul>
 *   <li>{@link #withPicked(int)} records the real pick result once ({@link #picked()} becomes true; the amount may be
 *       lower than planned, down to 0).</li>
 *   <li>{@link #plusDelivered(int)} adds a real drop result. {@link #heldAmount()} = picked − delivered is what the
 *       handling head carries.</li>
 *   <li>{@link #withTarget} reroutes the leftovers (§8); the target kind must be allowed for the type
 *       ({@link JobType#allowsTarget}).</li>
 *   <li>{@link #exchangedFor(Object)} records a <b>container exchange</b>: the carry continues under another key
 *       (M30, issue #21).</li>
 *   <li>{@link #filledFor(Object, Object, LocationKind)} records the <b>fill</b> of a fill trip: the carry continues
 *       under the filled key, towards the station that asked, still serving its request (M31, issue #21).</li>
 *   <li>{@link #withoutRequest()} detaches a retrieve job from a request that no longer exists.</li>
 * </ul>
 * All components are plain values (UUIDs, enums, ints), so the job persists as is. The canonical constructor validates
 * everything and throws {@link IllegalArgumentException} for inconsistent data; loaders catch that and skip the entry.
 *
 * @param id              stable identity, also across restarts
 * @param type            store or retrieve
 * @param source          where the items are picked ({@link JobType#sourceKind()})
 * @param target          where the items are dropped
 * @param targetKind      the kind of {@code target}
 * @param key             item key (exact identity)
 * @param plannedAmount   amount the planner reserved, at least 1
 * @param requestId       who is waiting for these items: the retrieval request a {@code RETRIEVE} job serves, or the
 *                        ingredient line ({@code core.production.SupplyLine}) of the production order a
 *                        {@code SUPPLY} job serves. Always empty for store and collect jobs — nothing asked for those
 *                        items, they simply arrived at an input or were fetched out of a machine
 *                        ({@link JobType#mayCarryRequestId()})
 * @param picked          whether the pick happened
 * @param pickedAmount    real pick result, {@code 0..plannedAmount}; 0 while not picked
 * @param deliveredAmount sum of the real drop results, {@code 0..pickedAmount}; 0 while not picked
 * @param <K>             item key type
 * @param <L>             location type
 */
public record TransportJob<K, L>(UUID id, JobType type, L source, L target, LocationKind targetKind, K key,
        int plannedAmount, Optional<UUID> requestId, boolean picked, int pickedAmount, int deliveredAmount) {
    public TransportJob {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(targetKind, "targetKind");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(requestId, "requestId");
        if (plannedAmount < 1)
            throw new IllegalArgumentException("plannedAmount must be at least 1: " + plannedAmount);
        if (!type.allowsTarget(targetKind))
            throw new IllegalArgumentException(type + " job cannot drop at a " + targetKind + " location");
        if (requestId.isPresent() && !type.mayCarryRequestId())
            throw new IllegalArgumentException(type + " jobs serve nobody and carry no request id");
        if (!picked && (pickedAmount != 0 || deliveredAmount != 0))
            throw new IllegalArgumentException("a job that was not picked has no picked or delivered amount: "
                    + pickedAmount + ", " + deliveredAmount);
        if (pickedAmount < 0 || pickedAmount > plannedAmount)
            throw new IllegalArgumentException("pickedAmount must be within 0.." + plannedAmount + ": " + pickedAmount);
        if (deliveredAmount < 0 || deliveredAmount > pickedAmount)
            throw new IllegalArgumentException("deliveredAmount must be within 0.." + pickedAmount + ": "
                    + deliveredAmount);
    }

    /** A new store job from an input station to a storage location. */
    public static <K, L> TransportJob<K, L> store(UUID id, L input, L storage, K key, int amount) {
        return new TransportJob<>(id, JobType.STORE, input, storage, LocationKind.STORAGE, key, amount, Optional.empty(),
                false, 0, 0);
    }

    /**
     * A new store job from an input station to an <b>accepting warehouse port</b> (M17, issue #12): items that arrived
     * at an input and that the warehouse hands over instead of storing.
     * <p>
     * A {@code STORE} job with an {@link LocationKind#OUTPUT} target, so everything downstream treats it as the store
     * job it is: nothing asked for the items ({@link JobType#mayCarryRequestId()}), they reserve capacity rather than
     * transit ({@code ReservationLedger#reservationsFor}), they are never counted as stored, and the crane uses the same
     * delivery context it uses for a retrieve.
     */
    public static <K, L> TransportJob<K, L> storeToPort(UUID id, L input, L port, K key, int amount) {
        return new TransportJob<>(id, JobType.STORE, input, port, LocationKind.OUTPUT, key, amount, Optional.empty(),
                false, 0, 0);
    }

    /** A new retrieve job from a storage location to an output station, serving {@code requestId} if not null. */
    public static <K, L> TransportJob<K, L> retrieve(UUID id, L storage, L output, K key, int amount,
            @Nullable UUID requestId) {
        return new TransportJob<>(id, JobType.RETRIEVE, storage, output, LocationKind.OUTPUT, key, amount,
                Optional.ofNullable(requestId), false, 0, 0);
    }

    /**
     * A new supply job from a storage location to a production station, serving the ingredient line {@code lineId} of
     * a production order ({@code docs/warehouse-system.md} §3.5, ADR-024).
     */
    public static <K, L> TransportJob<K, L> supply(UUID id, L storage, L station, K key, int amount,
            @Nullable UUID lineId) {
        return new TransportJob<>(id, JobType.SUPPLY, storage, station, LocationKind.PRODUCTION, key, amount,
                Optional.ofNullable(lineId), false, 0, 0);
    }

    /**
     * A new collect job from a <b>collecting</b> warehouse port to a storage location ({@code
     * docs/warehouse-system.md} §3.2.4, M18, issue #13): items the crane fetches out of the inventory the port is
     * attached to and stores like anything that arrived at an input.
     * <p>
     * Nobody asked for them ({@link JobType#mayCarryRequestId()} is false), they were never indexed stock
     * ({@link JobType#reservesSourceStock()} is false, so the job reserves capacity at its target), and they can never be
     * exported: {@link JobType#COLLECT} does not allow an {@link LocationKind#OUTPUT} target at all.
     */
    public static <K, L> TransportJob<K, L> collect(UUID id, L port, L storage, K key, int amount) {
        return new TransportJob<>(id, JobType.COLLECT, port, storage, LocationKind.STORAGE, key, amount,
                Optional.empty(), false, 0, 0);
    }

    /**
     * A new <b>fill trip</b> (M31, issue #21, ADR-073): pick {@code amount} empty containers of {@code emptyKey} from
     * {@code rack}, have the fluid bay at {@code bay} fill them, then go on to the station of request {@code requestId}
     * ({@link #filledFor}). Until the fill the target is the bay, a {@link LocationKind#STORAGE} location, so before the
     * pick the job reserves the empties as stock at the rack like any retrieve ({@link JobType#reservesSourceStock()}).
     */
    public static <K, L> TransportJob<K, L> fill(UUID id, L rack, L bay, K emptyKey, int amount,
            @Nullable UUID requestId) {
        return new TransportJob<>(id, JobType.FILL, rack, bay, LocationKind.STORAGE, emptyKey, amount,
                Optional.ofNullable(requestId), false, 0, 0);
    }

    /**
     * A new <b>pour trip</b> (issue #70, ADR-093): pump {@code millibuckets} of the fluid of fluid line {@code line} out
     * of the fluid bay at {@code bay} into the crane's tank and pour it into the tank compartment of production station
     * {@code station}. Its amounts are millibuckets ({@link JobType#carriesFluid()}) and its key is the line's key.
     */
    public static <K, L> TransportJob<K, L> pour(UUID id, L bay, L station, K key, int millibuckets, UUID line) {
        Objects.requireNonNull(line, "line");
        return new TransportJob<>(id, JobType.POUR, bay, station, LocationKind.PRODUCTION, key, millibuckets,
                Optional.of(line), false, 0, 0);
    }

    /**
     * A new <b>tank return trip</b> (issue #70, ADR-093, final review fix): {@code millibuckets} of fluid that are in a
     * free crane's tank and belong to no trip (a Crane Fluid Tank item fitted with fluid in it) go back into the fluid
     * bay at {@code bay}. The job pumps nothing: at its pick ({@link #isTankReturn()}) it takes on what the tank holds of
     * its fluid, then pours it into the same bay like a pour rerouted to a bay. It serves nobody, so it carries no
     * request id and no pour ledger counts it.
     */
    public static <K, L> TransportJob<K, L> tankReturn(UUID id, L bay, K key, int millibuckets) {
        return new TransportJob<>(id, JobType.POUR, bay, bay, LocationKind.STORAGE, key, millibuckets,
                Optional.empty(), false, 0, 0);
    }

    /**
     * A new <b>intake collect trip</b> (issue #77, ADR-094): pump up to {@code ceilingMb} of the fluid named by
     * {@code key} out of the buffer of the fluid intake at {@code intake} into the crane's tank and pour it into the
     * fluid bay at {@code bay}. Nobody asked for it, so it carries no request id.
     */
    public static <K, L> TransportJob<K, L> tankCollect(UUID id, L intake, L bay, K key, int ceilingMb) {
        return new TransportJob<>(id, JobType.TANK_COLLECT, intake, bay, LocationKind.STORAGE, key, ceilingMb,
                Optional.empty(), false, 0, 0);
    }

    /**
     * A new <b>output delivery trip</b> (issue #77, ADR-094): pump {@code millibuckets} out of the fluid bay at
     * {@code bay} and pour them into the fluid output at {@code output}, serving the output's demand {@code demand}.
     */
    public static <K, L> TransportJob<K, L> tankDeliver(UUID id, L bay, L output, K key, int millibuckets,
            UUID demand) {
        Objects.requireNonNull(demand, "demand");
        return new TransportJob<>(id, JobType.TANK_DELIVER, bay, output, LocationKind.FLUID_OUTPUT, key, millibuckets,
                Optional.of(demand), false, 0, 0);
    }

    /**
     * A new <b>output reclaim trip</b> (issue #77, ADR-094): pump up to {@code ceilingMb} of fluid the fluid output at
     * {@code output} no longer wants back into the fluid bay at {@code bay}. It serves nobody.
     */
    public static <K, L> TransportJob<K, L> tankReclaim(UUID id, L output, L bay, K key, int ceilingMb) {
        return new TransportJob<>(id, JobType.TANK_RECLAIM, output, bay, LocationKind.STORAGE, key, ceilingMb,
                Optional.empty(), false, 0, 0);
    }

    /**
     * Whether this is a {@link #tankReturn tank return trip} that has not picked yet: a pour whose target is a fluid bay
     * before the pump. A pour to a station gets a bay target only by a reroute, which comes after its pump.
     */
    public boolean isTankReturn() {
        return type == JobType.POUR && !picked && targetKind == LocationKind.STORAGE;
    }

    /**
     * A new <b>relocation</b> from one storage location to a better one (issue #46, ADR-079): stock a Warehouse
     * Optimizer asked to move up to a higher storage priority.
     * <p>
     * Nobody asked for the items ({@link JobType#mayCarryRequestId()} is false), they were indexed stock before the pick
     * and are again after the drop, and they can never leave the warehouse: {@link JobType#RELOCATE} allows a
     * {@link LocationKind#STORAGE} target only, so even a reroute keeps them inside.
     */
    public static <K, L> TransportJob<K, L> relocate(UUID id, L from, L to, K key, int amount) {
        return new TransportJob<>(id, JobType.RELOCATE, from, to, LocationKind.STORAGE, key, amount, Optional.empty(),
                false, 0, 0);
    }

    /** The kind of {@link #source()}. */
    public LocationKind sourceKind() {
        return type.sourceKind();
    }

    /** Items in the handling head: picked minus delivered (0 before the pick). */
    public int heldAmount() {
        return pickedAmount - deliveredAmount;
    }

    /** Whether the job was picked and everything picked is delivered (including a pick of 0). */
    public boolean isFinished() {
        return picked && heldAmount() == 0;
    }

    /** The request id or {@code null}, for persistence. */
    public @Nullable UUID requestIdOrNull() {
        return requestId.orElse(null);
    }

    /**
     * This job with the real pick result.
     *
     * @throws IllegalStateException    if the job was picked already
     * @throws IllegalArgumentException if {@code amount} is outside {@code 0..plannedAmount}
     */
    public TransportJob<K, L> withPicked(int amount) {
        if (picked)
            throw new IllegalStateException("job " + id + " was picked already");
        return new TransportJob<>(id, type, source, target, targetKind, key, plannedAmount, requestId, true, amount, 0);
    }

    /**
     * This job with {@code amount} more items delivered (a real drop result).
     *
     * @throws IllegalStateException    if the job was not picked
     * @throws IllegalArgumentException if {@code amount} is negative or more than {@link #heldAmount()}
     */
    public TransportJob<K, L> plusDelivered(int amount) {
        if (!picked)
            throw new IllegalStateException("job " + id + " was not picked");
        if (amount < 0 || amount > heldAmount())
            throw new IllegalArgumentException("delivered amount must be within 0.." + heldAmount() + ": " + amount);
        return new TransportJob<>(id, type, source, target, targetKind, key, plannedAmount, requestId, true,
                pickedAmount, deliveredAmount + amount);
    }

    /**
     * This job with another target (reroute). The request stays attached; a controller that reroutes a retrieve job
     * away from the request's output station detaches it with {@link #withoutRequest()}.
     *
     * @throws IllegalArgumentException if the type does not allow {@code kind}
     */
    public TransportJob<K, L> withTarget(L newTarget, LocationKind kind) {
        return new TransportJob<>(id, type, source, newTarget, kind, key, plannedAmount, requestId, picked, pickedAmount,
                deliveredAmount);
    }

    /**
     * This job carrying {@code newKey} instead, after a <b>container exchange</b> at its target (M30, issue #21, D1):
     * the head gave up every item it held there and received that many of {@code newKey} — a filled container went into
     * a fluid bay's tank and an empty one came back.
     * <p>
     * The carry starts again under the new key: {@code plannedAmount == pickedAmount == heldAmount()} with nothing
     * delivered, so the one invariant every reader of this record relies on — {@code heldAmount()} is what the handling
     * head really carries ({@code CraneExecution.reconcileHeadWithJob}) — holds across the swap. The id, type, source,
     * target and target kind are untouched, because it is the same trip: the reroute that follows excludes the target it
     * just happened at and the job's own history stays traceable.
     * <p>
     * <b>No new record component, and therefore no save-format change.</b> A saved job's key may now be the empty
     * container, which is exactly what makes an interruption right after the exchange survivable: the head and the job
     * agree on the new key the moment the swap returns, with no tick boundary in between.
     * <p>
     * <b>The request is dropped.</b> What the head holds now is not what the request's station was promised, so this
     * job serves nobody. That also makes {@code CraneExecution.reportRerouted}'s unconditional detach a no-op rather
     * than a second place the same rule lives.
     *
     * @throws IllegalStateException    if the job was not picked, or holds nothing to exchange
     * @throws IllegalArgumentException if {@code newKey} is the key the job already carries: an exchange is a swap, and
     *                                  "swapping" a key for itself would silently reset the delivered amount of a job
     *                                  that is part way through its deliveries
     */
    public TransportJob<K, L> exchangedFor(K newKey) {
        Objects.requireNonNull(newKey, "newKey");
        if (!picked)
            throw new IllegalStateException("job " + id + " was not picked");
        int held = heldAmount();
        if (held < 1)
            throw new IllegalStateException("job " + id + " holds nothing to exchange");
        if (newKey.equals(key))
            throw new IllegalArgumentException("job " + id + " already carries " + key + ", so that is no exchange");
        return new TransportJob<>(id, type, source, target, targetKind, newKey, held, Optional.empty(), true, held, 0);
    }

    /**
     * This fill trip after the <b>fill</b> at its bay (M31, issue #21, D2): the head gave up every empty container it
     * held and received that many of {@code filledKey}, and the trip goes on to {@code station}, the station of the
     * request it serves.
     * <p>
     * The one difference from {@link #exchangedFor}: the <b>request is kept</b>. A drained container is not what anybody
     * asked for, a filled one is exactly what the fill request asked for. Like an exchange it starts the carry again
     * under the new key ({@code plannedAmount == pickedAmount == heldAmount()}, nothing delivered), so the head and the
     * job agree on the new key the moment the fill returns. No new record component and no save-format change: a saved
     * fill trip is a {@code FILL} job whose key is either the empty container (still on its way to the bay) or the
     * filled one (on its way to the station).
     *
     * @throws IllegalStateException    if this is no fill trip, it was not picked or it holds nothing
     * @throws IllegalArgumentException if {@code filledKey} is the key it already carries, or {@code stationKind} is not
     *                                  a kind a fill trip may drop at
     */
    public TransportJob<K, L> filledFor(K filledKey, L station, LocationKind stationKind) {
        Objects.requireNonNull(filledKey, "filledKey");
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(stationKind, "stationKind");
        if (type != JobType.FILL)
            throw new IllegalStateException("job " + id + " is a " + type + " job, not a fill trip");
        if (!picked)
            throw new IllegalStateException("job " + id + " was not picked");
        int held = heldAmount();
        if (held < 1)
            throw new IllegalStateException("job " + id + " holds nothing to fill");
        if (filledKey.equals(key))
            throw new IllegalArgumentException("job " + id + " already carries " + key + ", so that is no fill");
        return new TransportJob<>(id, type, source, station, stationKind, filledKey, held, requestId, true, held, 0);
    }

    /**
     * This job with its source and target under other labels for the <b>same two places</b>: the one rename a
     * warehouse that was rebuilt under a working crane needs (M21, ADR-033).
     * <p>
     * Nothing about the job changes but the names — not the kind, not the amounts, not the request it serves — because
     * the blocks it picks from and drops into are the ones it always was. A label whose place really disappeared is
     * <b>not</b> renamed by the caller and reaches the crane as the missing location it already handles.
     */
    public TransportJob<K, L> relabelled(L newSource, L newTarget) {
        Objects.requireNonNull(newSource, "newSource");
        Objects.requireNonNull(newTarget, "newTarget");
        if (newSource.equals(source) && newTarget.equals(target))
            return this;
        return new TransportJob<>(id, type, newSource, newTarget, targetKind, key, plannedAmount, requestId, picked,
                pickedAmount, deliveredAmount);
    }

    /**
     * This job serving {@code newRequest} instead of the request it serves now (issue #84, ADR-098 D8): the owner it
     * works for lives on under a new id, as a Fluid Output that renewed its demand id while keeping its pending fluid.
     * Nothing else changes. A job without a request stays without one.
     *
     * @throws IllegalStateException if the job serves nobody
     */
    public TransportJob<K, L> withRequest(UUID newRequest) {
        Objects.requireNonNull(newRequest, "newRequest");
        if (requestId.isEmpty())
            throw new IllegalStateException("job " + id + " serves no request to move to " + newRequest);
        if (requestId.get().equals(newRequest))
            return this;
        return new TransportJob<>(id, type, source, target, targetKind, key, plannedAmount, Optional.of(newRequest),
                picked, pickedAmount, deliveredAmount);
    }

    /** This job without a request (the request was cancelled, or the items go elsewhere). */
    public TransportJob<K, L> withoutRequest() {
        if (requestId.isEmpty())
            return this;
        return new TransportJob<>(id, type, source, target, targetKind, key, plannedAmount, Optional.empty(), picked,
                pickedAmount, deliveredAmount);
    }
}
