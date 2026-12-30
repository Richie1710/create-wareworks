package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.head.InventoryGrabber;
import dev.wareworks.content.crane.head.TransferContexts;
import dev.wareworks.content.fluid.FluidDemandStation;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.WarehouseInputBlockEntity;
import dev.wareworks.content.station.WarehouseOutputBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.inventory.LocationCount;
import dev.wareworks.core.job.CraneSpeeds;
import dev.wareworks.core.job.IntakeTrip;
import dev.wareworks.core.job.JobPlanner;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.Reservation;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.PlanResult;
import dev.wareworks.core.job.PlannedJob;
import dev.wareworks.core.job.PlannerInput;
import dev.wareworks.core.job.RefusalMemory;
import dev.wareworks.core.job.RelocationReason;
import dev.wareworks.core.job.RerouteTarget;
import dev.wareworks.core.job.ReservationLedger;
import dev.wareworks.core.job.ReservationView;
import dev.wareworks.core.job.RetrievalRequest;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.job.TravelTimeModel;
import dev.wareworks.core.optimizer.RelocationStock;
import dev.wareworks.core.port.PortSettings;
import dev.wareworks.core.traffic.CraneChoice;
import dev.wareworks.core.traffic.MemberJobs;
import dev.wareworks.core.traffic.TrackGraph;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.core.warehouse.LocationRecord;
import dev.wareworks.core.warehouse.RouteTable;
import dev.wareworks.util.LogThrottle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Job dispatch of a warehouse controller ({@code docs/warehouse-system.md} §7.1, §7.3, §8): plans jobs for the linked
 * crane, keeps the {@link ReservationLedger} and answers reroute requests. It never moves items. Owned by one
 * {@link WarehouseControllerBlockEntity}; server thread only.
 * <p>
 * <b>Production</b> ({@code docs/warehouse-system.md} §3.5, ADR-024): the ingredients open production orders still owe
 * their stations are handed to the planner as {@code supplies}, which plans them as {@code SUPPLY} jobs after the
 * retrieval requests and before storing. The controller owns the orders themselves; dispatch only moves their items.
 * <p>
 * <b>Dispatch</b> runs every {@code dispatchIntervalTicks}, only while the dock is loaded and
 * {@link StackerCraneBlockEntity#canAcceptJob()} (idle, empty head, powered, not paused, its chunk ticking). During a
 * {@code fullBackoffTicks} back-off after {@link NoJobReason#WAREHOUSE_FULL} only retrieves are planned (a player waits
 * for them, and they free space). Without open requests and buffered input items nothing is planned (one block entity
 * lookup per input station). Otherwise it builds a {@link PlannerInput} from the membership records (shared inventory
 * aliases excluded), the stock index, the request queue, the input buffers and live simulations through
 * {@link TransferContexts} (interface capability, input extract, output insert), plans, reserves the job and assigns it.
 * <p>
 * <b>Refusals.</b> A storage location whose live simulation gives nothing is remembered for that key
 * ({@link RefusalMemory}) until it is read again ({@link #forgetRefusals}) or {@value #REFUSAL_MEMORY_TICKS} ticks pass;
 * the planner skips it without spending its live simulation budget, so more restricted locations than the budget never
 * stall planning.
 * <p>
 * <b>Store filters</b> ({@code docs/warehouse-system.md} §3.1, ADR-021) are answered from the controller's
 * {@link AisleFilters} cache, so a planning run costs one map lookup per storage candidate instead of one block entity
 * lookup per candidate. A location whose filter rejects the item is skipped before the capacity estimate, so it never
 * reaches a live simulation and never enters the refusal memory. {@link NoJobReason#NO_MATCHING_FILTER} arms the same
 * {@code fullBackoffTicks} back-off as {@link NoJobReason#WAREHOUSE_FULL}: it is at least as persistent (no retrieval
 * ever makes a filter match), and the candidate scan it would repeat is longest in a heavily partitioned warehouse.
 * <p>
 * <b>Accepting warehouse ports</b> ({@code docs/warehouse-system.md} §3.2, M17, issue #12, ADR-029) reach the planner as
 * {@code ports} plus {@code portRank}, answered from the controller's {@link AislePorts} cache. The <b>whole policy</b> is
 * applied here rather than in the planner: the list contains only the ports whose direction accepts and whose redstone
 * gate is open right now ({@code WarehouseControllerBlockEntity#acceptingPorts}), so "off means off" is a property of the
 * list and the planner stays free of redstone. A port's filter is answered by the same {@code storeFilter} as a storage
 * location's, so a rejecting one is dropped before any live simulation, and a port is never entered into the refusal
 * memory: it has no snapshot round robin that would forget the entry.
 * <p>
 * <b>Collecting warehouse ports</b> ({@code docs/warehouse-system.md} §3.2.4, M18, issue #13) reach the planner as
 * {@code collectSources} plus {@code collectBuffers}, answered from the controller's {@link AisleCollections} cache. The
 * whole policy is applied there, exactly as it is for the accepting ports, and the <b>arrival</b> round robin the planner
 * then walks covers the input stations and the collecting ports as one list from one cursor
 * ({@link PlanResult#nextArrivalCursor()}), so neither starves the other while a player's request and a production order's
 * ingredients are still planned first.
 * <p>
 * <b>A retrieve into a warehouse port</b> (M27, issue #18, ADR-065) is sized by the port's live room when it is planned
 * ({@code roomBound}, {@code stackSize}): it carries at most what the port takes and sets off only for the whole trip or
 * one full stack of it. A port nobody empties therefore reports {@link NoJobReason#OUTPUT_FULL}, which arms no back-off,
 * and never holds the crane with the items in its claw; a warehouse terminal still does, as before. That holds while the
 * world runs, because a port's room only grows between the plan and the drop. A trip planned before a restart that
 * lowered {@code outputBufferSlots}, or a crane saved waiting in front of a port before M27, finds less room at its
 * drop: {@code CraneExecution} then drops what the port takes and takes the rest back into storage at the first retry
 * where the port takes nothing, and the request, which stays open, is planned again once the port has room.
 * <p>
 * <b>Several cranes</b> (issue #14, ADR-075 §8, §9): a warehouse whose controller lists more than one crane plans in a
 * loop while a crane is free ({@link #tickCranes}). One planner run decides <i>what</i> to do, with the union of what
 * the free cranes may reach; the <b>nearest free crane</b> takes it ({@link CraneChoice}: approach time at its own
 * speeds, then blocks, then crane number), and the work is planned once more from that crane's own point if it was not
 * the one the first run started from. A crane may serve a rack below its own mast, not served from another crane's
 * dock, and reachable without passing a crane that has a job ({@link CraneChoice.Eligibility}). The ledger holds every
 * crane's job, so no two jobs promise the same stock, room, buffered items or port room, and a collecting port is
 * collected by one crane at a time. A warehouse of one crane takes none of these paths: its dispatch is literally the
 * one it was.
 * <p>
 * <b>Warehouse Optimizer orders</b> (issue #46, ADR-079) reach the planner as {@code relocations}, the last stage it
 * plans and only when nothing else produced a job. A running order is work for the cheap pre-check and for a back-off
 * alike ({@link #hasWork}): it is not an arrival, so a "warehouse full" back-off does not stop it, and a relocation
 * planned beside a full input re-arms that back-off itself. A relocation handed to a crane spends one of its order's
 * trips; an item the planner found nowhere better for ends, but only when no other crane held a job during that run,
 * because a busy crane limits what the others may reach. While one does, such an item is searched once more with the
 * reach the warehouse has when every crane is free ({@link #exhaustedEverywhere}), so an item with nowhere better to
 * go ends in a warehouse that always has a crane at work as well.
 * <p>
 * <b>Reservations are derived from the crane's job</b> ({@code docs/warehouse-system.md} §7.4): every report re-tracks
 * the reported job, and every dispatch interval the ledger is rebuilt from the dock's current job
 * ({@link #adopt}), which also adopts the job of a crane that a new or reloaded controller finds. Reservations of
 * requests this controller does not know (any more) are detached, so they never count as backing a request.
 */
final class CraneDispatch {
    /** How long a storage location that gave nothing in a live simulation is skipped for that key, at most. */
    static final long REFUSAL_MEMORY_TICKS = 1200;
    /** Bound of the remembered refusals per direction (insert, extract). */
    static final int MAX_REMEMBERED_REFUSALS = 4096;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long NO_BACKOFF = Long.MIN_VALUE;

    private final WarehouseControllerBlockEntity controller;
    private final ReservationLedger<ItemKey, RackPosition> ledger = new ReservationLedger<>();
    private final ReservationView<ItemKey, RackPosition> ledgerView = ledger.readOnlyView();
    private final JobPlanner<ItemKey, RackPosition> planner = new JobPlanner<>(Function.identity());
    private final RefusalMemory<ItemKey, RackPosition> insertRefusals = new RefusalMemory<>(REFUSAL_MEMORY_TICKS,
            MAX_REMEMBERED_REFUSALS);
    private final RefusalMemory<ItemKey, RackPosition> extractRefusals = new RefusalMemory<>(REFUSAL_MEMORY_TICKS,
            MAX_REMEMBERED_REFUSALS);
    /**
     * The jobs whose reservations the ledger holds right now, by id: the crane's current job, as the ledger itself is
     * rebuilt from it. Kept beside the ledger for the fill ledger (M31, issue #21, D5), which needs the jobs and not
     * their reservations. Never saved.
     */
    private final Map<UUID, TransportJob<ItemKey, RackPosition>> tracked = new LinkedHashMap<>();
    private int arrivalCursor;
    private long nextDispatchTick = NO_BACKOFF;
    private long backoffUntilTick = NO_BACKOFF;
    @Nullable
    private NoJobReason lastReason;
    /**
     * Every reason of the last planning run that found nothing ({@link #lastReason} is its first): a tank line's
     * {@code NO_TANK_CRANE} or {@code STATION_TANK_BOUND} (issue #70) stands beside the {@code NOT_IN_STOCK} of the
     * request that waits for the product, which comes first.
     */
    private Set<NoJobReason> lastReasons = Set.of();
    /**
     * Why each input station's items got no job in the last planning run that surveyed it (issue #53): the reason its
     * own goggles show while it holds items ({@link #storeReasonAt}). Updated by every run that reached the arrival
     * stage, removed for an input a store job was just planned from, and cleared when nothing waits anywhere. Not saved:
     * the first run after a load answers again.
     */
    private final Map<RackPosition, NoJobReason> storeReasons = new HashMap<>();
    /**
     * Whether the planning run being built skipped at least one rack because the crane cannot drive to it. Set while
     * the input is built and read when the planner came back empty, so the goggles name the rails rather than the
     * stock (M21, ADR-033).
     */
    private boolean unreachableSkipped;
    /**
     * The warehouse ports another crane is already bringing a retrieve to, while a warehouse of several cranes plans
     * (issue #14, ADR-075 §9): a port's room is measured live when a trip is planned, and two cranes sizing their trips
     * by the same room would bring twice what it takes. One crane per port at a time; always empty for one crane.
     */
    private Set<RackPosition> busyPorts = Set.of();
    /**
     * Per crane dock of a warehouse with several (issue #14, ADR-075 §9): the last job seen on that crane, from its
     * block entity while its chunk ticks and from its reports. A crane whose chunk is away keeps its reservations through
     * this, so no other crane is planned against its stock, its room or its share of a request. Saved with the cranes
     * ({@code ControllerPersistence#writeCranes}); always empty for a warehouse of one crane.
     */
    private final MemberJobs<BlockPos, TransportJob<ItemKey, RackPosition>> memberJobs = new MemberJobs<>();
    /**
     * Rate limits for the storage-interop diagnostics. A one-shot latch was used before, which silenced every
     * <b>other</b> failing inventory of this aisle for the rest of the controller's life.
     */
    private final LogThrottle planningFailures = new LogThrottle();
    private final LogThrottle tankReturns = new LogThrottle();
    /**
     * Per dock: the game time before which a crane whose tank holds fluid no trip owns is not asked again for a tank
     * return trip, after no bay it reaches took the fluid (final review fix). Never saved.
     */
    private final Map<BlockPos, Long> tankReturnRetry = new HashMap<>();
    /** How long a crane no bay takes its tank's fluid from waits before the bays are asked again. */
    static final long TANK_RETURN_RETRY_TICKS = 100L;
    private final LogThrottle simulationFailures = new LogThrottle();
    /**
     * Per fluid station (issue #77, ADR-094): the game time before which an intake whose fluid no bay takes now, or that a
     * stock keeper's maximum holds, is not asked again for a collect trip ({@link #TANK_RETURN_RETRY_TICKS}). Cleared when
     * the intake's buffer changes state ({@link #onFluidStationChanged}), pruned with the members. Never saved.
     */
    private final Map<RackPosition, Long> intakeRetry = new HashMap<>();
    /**
     * Why a fluid station's fluid waits for a crane (issue #77): {@code WAREHOUSE_FULL} (no bay takes it),
     * {@code AT_MAXIMUM} (a stock keeper's maximum) or {@code NO_TANK_CRANE}. Kept apart from {@link #lastReason} and
     * {@link #lastReasons} on purpose: a full bay for one fluid must never arm the "warehouse full" back-off or hold back
     * the storing of items. Never saved.
     */
    private final Map<RackPosition, NoJobReason> fluidStationReasons = new HashMap<>();
    /**
     * Per fluid intake (issue #82, ADR-096 P5): the game time before which an intake holding a fluid an open order waits
     * for is not collected <b>ahead of other work</b> again. It may still be collected by an idle crane. Bounds how much
     * of the crane's time a pipe that keeps filling an awaited intake can take. Pruned with the members, never saved.
     */
    private final Map<RackPosition, Long> awaitedCollectAfter = new HashMap<>();
    /** At most one collect ahead of other work per intake in this many ticks (issue #82, ADR-096 P5). */
    static final long AWAITED_COLLECT_GAP_TICKS = 100L;

    CraneDispatch(WarehouseControllerBlockEntity controller) {
        this.controller = controller;
    }

    ReservationView<ItemKey, RackPosition> reservations() {
        return ledgerView;
    }

    /**
     * Jobs whose drop into a fluid bay was just refused ({@link #hasPlaceKeepingItem}), with that bay, until their next
     * reroute. Not saved: after a rejoin that reroute asks afresh.
     */
    private final Map<UUID, RackPosition> refusedAtBay = new HashMap<>();
    /** The pour {@link #planPourReroute} is looking for a bay for, only while it does ({@link #jobsOnTheirWay}). */
    @Nullable
    private UUID reroutedPour;

    /**
     * Items of {@code key} that jobs are bringing into storage locations that keep them as items (ADR-089 amendment),
     * from the ledger's room reservations: with {@code arrivals} the jobs that bring items into the warehouse (a store
     * or collect trip, which production orders are credited for), otherwise the ones that put items back (a retrieve,
     * supply or fill leftover). A relocation is neither, and a fluid bay or a port keeps nothing.
     */
    long boundForShelves(ItemKey key, boolean arrivals) {
        long bound = 0L;
        for (Reservation<ItemKey, RackPosition> reservation : ledger.reservations()) {
            if (reservation.kind() != Reservation.Kind.CAPACITY || !reservation.key().equals(key))
                continue;
            TransportJob<ItemKey, RackPosition> job = tracked.get(reservation.jobId());
            if (job != null && job.type() != JobType.RELOCATE && job.targetKind() == LocationKind.STORAGE
                    && job.type().bringsItemsIn() == arrivals
                    && !controller.takesFluidContainers(reservation.location()))
                bound += reservation.amount();
        }
        return bound;
    }

    /** The jobs the ledger holds reservations for (unmodifiable copy): the crane's current job, if any. */
    List<TransportJob<ItemKey, RackPosition>> trackedJobs() {
        return List.copyOf(tracked.values());
    }

    /**
     * The jobs that may be bringing fluid into a bay (issue #72, {@link InboundFluid}), read from the cranes themselves so
     * a job given out or rerouted a moment ago counts. Left out are the pour being rerouted right now, whose own leftover
     * must not take the room it is looking for, and the job of a crane that holds its load or is not loaded: it is on its
     * way nowhere now, and is rerouted if its bay no longer takes the fluid.
     */
    List<TransportJob<ItemKey, RackPosition>> jobsOnTheirWay() {
        List<TransportJob<ItemKey, RackPosition>> jobs = new ArrayList<>();
        for (StackerCraneBlockEntity crane : controller.cranes()) {
            if (crane.craneState().phase() != CranePhase.HOLDING)
                crane.currentJob().filter(job -> !job.id().equals(reroutedPour)).ifPresent(jobs::add);
        }
        return jobs;
    }

    /**
     * Items of {@code key} a Warehouse Optimizer is moving right now (issue #46, ADR-079): the planned amount of every
     * tracked {@code RELOCATE} job that has not picked yet, whose stock reservation backs no request, and the held amount
     * of every one that has, whose items are out of the index until the drop. The controller adds it back to what a
     * request may claim and takes it off what may still move ({@link RelocationStock}). A walk over the tracked jobs,
     * one per crane, which are exactly the jobs whose reservations the ledger holds.
     */
    long relocatingInFlight(ItemKey key) {
        return RelocationStock.inFlight(tracked.values(), key);
    }

    /**
     * Items of {@code key} the tracked {@code RELOCATE} jobs have planned and not picked yet: still indexed at their
     * source and promised as room at their target, so the controller takes them off what comes in
     * ({@link RelocationStock#inbound}).
     */
    long relocatingPlanned(ItemKey key) {
        return RelocationStock.planned(tracked.values(), key);
    }

    /** What the tracked {@code RELOCATE} jobs are moving, per item ({@link RelocationStock#byKey}). */
    Map<ItemKey, RelocationStock.Moving> relocationsByKey() {
        return RelocationStock.byKey(tracked.values());
    }

    Optional<NoJobReason> lastReason() {
        return Optional.ofNullable(lastReason);
    }

    /**
     * Every reason of the last planning run that found nothing ({@link #lastReason()} is its first); empty once a job was
     * planned.
     */
    Set<NoJobReason> lastReasons() {
        return lastReasons;
    }

    /** Why the items at input station {@code input} got no job in the last run that surveyed it (issue #53). */
    Optional<NoJobReason> storeReasonAt(RackPosition input) {
        return Optional.ofNullable(storeReasons.get(input));
    }

    /**
     * Keeps what a planning run said about each input station it surveyed (issue #53). A store job planned from an
     * input clears that input's reason: its items are on their way. Only the first round of a dispatch is kept: a later
     * round ({@code assigned}) plans with the reach of the cranes still free, so "full" or "no free place for this
     * item type" there may only mean that the place lies behind a crane already given a job (review fix, issue #53).
     */
    private void noteStoreReasons(PlanResult<ItemKey, RackPosition> result, boolean assigned) {
        if (!assigned)
            storeReasons.putAll(result.storeReasons());
        result.job().map(PlannedJob::job).ifPresent(this::clearStoreReason);
    }

    private void clearStoreReason(TransportJob<ItemKey, RackPosition> job) {
        if (job.type() == JobType.STORE)
            storeReasons.remove(job.source());
    }

    boolean isBackingOff(long now) {
        return now < backoffUntilTick;
    }

    /** The aisle is gone or replaced: no reservations, no planning state. */
    void reset() {
        unreachableSkipped = false;
        memberJobs.clear();
        ledger.clear();
        tracked.clear();
        insertRefusals.clear();
        extractRefusals.clear();
        lastReason = null;
        lastReasons = Set.of();
        backoffUntilTick = NO_BACKOFF;
        arrivalCursor = 0;
    }

    /** The storage location at {@code rack} was read again or left the aisle: its remembered refusals are void. */
    void forgetRefusals(RackPosition rack) {
        insertRefusals.forget(rack);
        extractRefusals.forget(rack);
    }

    // --- dispatch ------------------------------------------------------------------------------------------------

    void tick(Level level, WarehouseLayout layout, long now) {
        if (now < nextDispatchTick)
            return;
        nextDispatchTick = now + Math.max(1, WareworksConfig.dispatchIntervalTicks());
        noteFluidStations(level, layout);
        Optional<CraneTraffic> traffic = controller.traffic();
        if (traffic.isPresent()) {
            tickCranes(level, layout, now, traffic.get());
            return;
        }
        Optional<StackerCraneBlockEntity> dock = controller.linkedDockEntity();
        if (dock.isEmpty())
            return;
        adopt(dock.get().currentJob());
        controller.retainOptimizerTrips(tracked.keySet());
        if (!dock.get().canAcceptJob())
            return;
        // The machine stands on rails this warehouse does not contain, so there is no candidate it could drive to and
        // no plan worth building. Reported rather than papered over with the aisle at the dock: pretending it stood
        // there made the planner rank a whole warehouse of candidates for a crane that is somewhere else, hand it a
        // job, and have the crane's own location check abort that job on its very next tick — every dispatch interval,
        // for as long as the rail stayed broken (M21 review fix, ADR-033). The crane puts itself back on the rails
        // within a tick or two ({@code CraneExecution#recoverLostAisle}); until it has, this is the honest answer.
        if (!isOnTheWarehouse(layout, dock.get().craneState().pose())) {
            lastReason = NoJobReason.UNREACHABLE;
            lastReasons = Set.of(lastReason);
            return;
        }
        if (returnTankFluid(level, layout, dock.get(), reachOf(layout, dock.get()), dock.get().currentSpeeds(), now))
            return;
        // Made fluid an open order waits for is collected before requests, supplies and stores (issue #82): a full
        // input must not keep the order from its result until it times out.
        if (collectAwaitedFluid(level, layout, dock.get(), reachOf(layout, dock.get()), dock.get().currentSpeeds(),
                now))
            return;
        // The "warehouse full" back-off holds back storing only. Retrieves serve a waiting player, and supplies take
        // items *out* of storage for a production order, so both free space rather than needing it (ADR-024).
        boolean retrieveOnly = isBackingOff(now);
        // Gated once per dispatch, then used by both the pre-check and the planner input: the list costs a block state and
        // up to two block entity lookups per collecting port, and building it twice threw one of them away and let the two
        // answers disagree within one tick (M18 review). During a back-off nothing collects, so it is not built at all.
        List<RackPosition> collectSources = retrieveOnly ? List.of() : controller.collectSources();
        if (retrieveOnly ? !hasBackoffWork() : !hasWork(level, layout, collectSources)) {
            if (!retrieveOnly) {
                lastReason = NoJobReason.NO_WORK;
                lastReasons = Set.of(lastReason);
                storeReasons.clear();
            }
            collectIntakeFluid(level, layout, dock.get(), reachOf(layout, dock.get()), dock.get().currentSpeeds(), now);
            return;
        }
        PlannerInput.Builder<ItemKey, RackPosition> builder = input(level, layout, dock.get(), collectSources)
                .inputCursor(arrivalCursor)
                .relocations(controller.relocationNeeds());
        // The back-off suppresses the whole arrival stage, collecting included (M18, issue #13): the collect branch walks
        // the same storage candidates the back-off exists to protect, so leaving it in would repeat exactly the candidate
        // scan that armed it.
        if (retrieveOnly)
            builder.inputs(List.of()).collectSources(List.of());
        PlanResult<ItemKey, RackPosition> result;
        try {
            result = planner.plan(builder.build());
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(now))
                LOGGER.error("Warehouse controller at {} could not plan a job", controller.getBlockPos(), e);
            return;
        }
        if (!retrieveOnly) {
            arrivalCursor = result.nextArrivalCursor();
            noteStoreReasons(result, false);
        }
        // One crane: no other crane can have held a job during this run, so "nothing found" means "nothing fits".
        controller.onRelocationsExhausted(result.relocationReasons());
        if (result.job().isEmpty()) {
            noJob(result, retrieveOnly, now);
            // Requests, supplies, stores and relocations came first: only a crane the planner left without a job empties
            // an intake, so a pipe that never stops filling cannot keep it from other work (issue #77).
            collectIntakeFluid(level, layout, dock.get(), reachOf(layout, dock.get()), dock.get().currentSpeeds(), now);
            return;
        }
        TransportJob<ItemKey, RackPosition> job = result.job().get().job();
        jobPlanned(result, job, retrieveOnly, now);
        track(job);
        if (!dock.get().assignJob(job)) {
            release(job.id());
            return;
        }
        controller.onRelocationAssigned(job);
        // M19 (issue #10): the aisle now has a crane job, which is the most common reason to hold its chunks. Event
        // driven on purpose — the controller never polls for this.
        controller.markChunkKeepDirty();
        spendPortToken(job, job.target(), job.targetKind());
        spendCollectToken(job);
    }

    /**
     * What a planning run that found nothing to do leaves behind: the reason the goggles show, and the back-off for the
     * reasons whose candidate scan is worth not repeating.
     */
    private void noJob(PlanResult<ItemKey, RackPosition> result, boolean retrieveOnly, long now) {
        if (retrieveOnly)
            return; // the back-off's planning result stays
        // A rack the crane cannot drive to was skipped exactly like one in an unloaded chunk, so the planner's own
        // answer would be about stock or filters — true of what was left, and useless to a player whose rails are
        // broken. UNREACHABLE arms no back-off: it is a map lookup, not a candidate scan (M21, ADR-033).
        lastReason = unreachableSkipped ? NoJobReason.UNREACHABLE
                : result.primaryReason().orElse(NoJobReason.NO_WORK);
        lastReasons = unreachableSkipped || result.reasons().isEmpty() ? Set.of(lastReason)
                : Set.copyOf(result.reasons());
        armBackoff(result, now);
    }

    /**
     * What a planning run that found {@code job} leaves behind. Any job clears the reason the goggles show, as it always
     * did, except a <b>relocation</b> (issue #46, ADR-079): it is planned only after every other stage came back empty,
     * so the goggles keep what those stages said, and a relocation found beside an input whose items fit nowhere re-arms
     * the back-off — otherwise a running optimizer order would repeat the very candidate scan the back-off protects on
     * every dispatch. During a back-off nothing changes, as for any job.
     */
    private void jobPlanned(PlanResult<ItemKey, RackPosition> result, TransportJob<ItemKey, RackPosition> job,
            boolean retrieveOnly, long now) {
        if (job.type() != JobType.RELOCATE) {
            lastReason = null;
            lastReasons = Set.of();
            return;
        }
        if (retrieveOnly)
            return;
        lastReason = result.primaryReason().orElse(null);
        lastReasons = Set.copyOf(result.reasons());
        armBackoff(result, now);
    }

    /** Arms the {@code fullBackoffTicks} back-off for the reasons whose candidate scan is worth not repeating. */
    private void armBackoff(PlanResult<ItemKey, RackPosition> result, long now) {
        // Both mean "this input's items fit nowhere right now", and re-running the full candidate scan every
        // dispatch interval would cost the most in exactly the warehouse that produces them (ADR-021, §7.4).
        // NoJobReason.AT_MAXIMUM deliberately does not belong here (M15): a stock rule's maximum is answered by
        // one lookup before any candidate work, so there is no expensive scan to protect, and backing off would
        // stop storing for every other input of the aisle because a single item type is capped on purpose.
        // NoJobReason.PORT_FULL does belong here (M17): unlike a maximum it is reached only after a full candidate
        // walk with an estimate and a live simulation per candidate, which is exactly the work this back-off exists
        // to protect, and an overflow port that is full stays full until a funnel drains it.
        // NoJobReason.COLLECT_SOURCE_EMPTY does not belong here either (M18 review), with M15's argument again: a
        // machine that hands nothing out is answered by a map lookup and at most one live extract per item type,
        // before any candidate is ranked — and it is the resting state of every production loop, so backing off would
        // suspend storing from every input station of the aisle for as long as a machine is empty.
        // NoJobReason.OUTPUT_FULL stays out as well (M27, ADR-065): a warehouse port too full for a whole trip costs
        // one live simulation per open request, and storing has to go on while it waits to be emptied.
        // NoJobReason.NO_EMPTY_CONTAINERS stays out too (M31, issue #21): a fill request that lacks an empty container
        // is answered by index lookups before any live call, and backing off would stop storing from every input
        // of the aisle — including the input a bucket arriving would cure the request through.
        // NoJobReason.AWAITED_AS_ITEM belongs here as WAREHOUSE_FULL does: it ends the same candidate walk.
        // NoJobReason.NO_TANK_CRANE and STATION_TANK_BOUND stay out (issue #70): each is one answer before any candidate,
        // and backing off would stop storing from every input while a tank line merely waits for a crane or a pump.
        if (result.reasons().contains(NoJobReason.WAREHOUSE_FULL)
                || result.reasons().contains(NoJobReason.AWAITED_AS_ITEM)
                || result.reasons().contains(NoJobReason.NO_MATCHING_FILTER)
                || result.reasons().contains(NoJobReason.NO_LOCATION_FOR_TYPE)
                || result.reasons().contains(NoJobReason.PACKAGE_BAY_NEEDS_FILTER)
                || result.reasons().contains(NoJobReason.PORT_FULL))
            backoffUntilTick = now + Math.max(1, WareworksConfig.fullBackoffTicks());
    }

    // --- several cranes (issue #14, ADR-075 §8) ----------------------------------------------------------------------

    /** One free crane of a dispatch run: where it stands, its speeds, and what it may serve. */
    private record FreeCrane(StackerCraneBlockEntity crane, int number, CranePose pose, CraneSpeeds speeds,
                             Predicate<RackPosition> reach) {
    }

    /**
     * The dispatch of a warehouse with several cranes: while a crane is free, one run plans what to do with the union
     * of what the free cranes may reach, the nearest eligible free crane takes it, and the work is planned once more
     * from that crane's own point when it was not the crane the run started from. At most two planner runs per job,
     * so at most twice as many as there are free cranes per dispatch interval.
     */
    private void tickCranes(Level level, WarehouseLayout layout, long now, CraneTraffic traffic) {
        List<StackerCraneBlockEntity> cranes = controller.cranes();
        adopt(warehouseJobs(traffic));
        controller.retainOptimizerTrips(tracked.keySet());
        List<FreeCrane> free = new ArrayList<>();
        for (StackerCraneBlockEntity crane : cranes) {
            // A stranded crane and one the warehouse has no room for any more finish what they carry and take nothing.
            if (crane.canAcceptJob() && isOnTheWarehouse(layout, crane.craneState().pose())
                    && !isStranded(traffic, crane) && !controller.isLeaving(crane.getBlockPos()))
                free.add(freeCrane(layout, crane));
        }
        // Fluid in a free crane's tank that no trip owns goes back into a bay before the crane takes other work.
        // A crane that took a return trip is busy now: the reach of every crane after it is worked out again, so
        // nobody is sent past it (§8.2).
        boolean returned = false;
        for (int i = 0; i < free.size(); ) {
            FreeCrane candidate = returned ? freeCrane(layout, free.get(i).crane()) : free.get(i);
            if (returnTankFluid(level, layout, candidate.crane(), candidate.reach(), candidate.speeds(), now)) {
                free.remove(i);
                returned = true;
            } else {
                free.set(i, candidate);
                i++;
            }
        }
        // tankReturnRetry only holds docks that are still cranes of this warehouse.
        tankReturnRetry.keySet().removeIf(dock -> cranes.stream().noneMatch(crane -> crane.getBlockPos().equals(dock)));
        if (free.isEmpty())
            return;
        // Made fluid an open order waits for goes to the nearest free tank crane before the planner runs (issue #82).
        if (collectAwaitedForFreeCranes(level, layout, free, now))
            returned = true;
        if (free.isEmpty())
            return;
        // The cranes that were free before the planner ran: whichever of them is still free afterwards may empty an
        // intake (issue #77), including one a round skipped because it could do nothing alone.
        List<StackerCraneBlockEntity> idle = new ArrayList<>(free.size());
        for (FreeCrane candidate : free)
            idle.add(candidate.crane());
        boolean retrieveOnly = isBackingOff(now);
        List<RackPosition> collectSources = retrieveOnly ? List.of() : controller.collectSources();
        if (retrieveOnly ? !hasBackoffWork() : !hasWork(level, layout, collectSources)) {
            if (!retrieveOnly) {
                lastReason = NoJobReason.NO_WORK;
                lastReasons = Set.of(lastReason);
                storeReasons.clear();
            }
            collectForIdleCranes(level, layout, idle, now);
            return;
        }
        planAll(level, layout, now, traffic, free, collectSources, retrieveOnly, returned);
        collectForIdleCranes(level, layout, idle, now);
    }

    /** The planner's rounds of {@link #tickCranes}: while a crane is free, plan one job and give it to the nearest. */
    private void planAll(Level level, WarehouseLayout layout, long now, CraneTraffic traffic, List<FreeCrane> free,
            List<RackPosition> collectSources, boolean retrieveOnly, boolean returned) {
        boolean assigned = false;
        try {
            while (!free.isEmpty()) {
                // One crane collects from a port at a time: a second trip would find the machine empty, and one crane
                // brings a retrieve to a port at a time: a second would be sized by the same room (ADR-075 §9).
                List<TransportJob<ItemKey, RackPosition>> working = warehouseJobs(traffic);
                busyPorts = portsReceiving(level, layout, working);
                // A crane that took a job in the last round is busy now, and nobody is sent past it (§8.2).
                if (assigned || returned)
                    free.replaceAll(candidate -> freeCrane(layout, candidate.crane()));
                returned = false;
                Planned planned = planOne(level, layout, now, free, withoutCollectedPorts(collectSources, working),
                        retrieveOnly, assigned, !working.isEmpty());
                if (planned == Planned.NOTHING)
                    return;
                assigned |= planned == Planned.ASSIGNED;
            }
        } finally {
            busyPorts = Set.of();
        }
    }

    /**
     * After the planner's rounds: every crane of {@code idle} that is still free and has a tank may empty a fluid intake
     * ({@link #collectIntakeFluid}). A crane that took a collect is busy, so the reach of every crane after it is worked
     * out again (§8.2); the collect is tracked at once, so the next crane never books the same intake.
     */
    private void collectForIdleCranes(Level level, WarehouseLayout layout, List<StackerCraneBlockEntity> idle,
            long now) {
        if (controller.fluidInputStations().isEmpty() && controller.fluidOutputStations().isEmpty())
            return;
        for (StackerCraneBlockEntity crane : idle) {
            if (!crane.hasTank() || !crane.canAcceptJob())
                continue;
            FreeCrane candidate = freeCrane(layout, crane);
            collectIntakeFluid(level, layout, crane, candidate.reach(), candidate.speeds(), now);
        }
    }

    /**
     * Gives free crane {@code crane} an <b>awaited collect</b> (issue #82, ADR-096 P5): a collect trip out of a fluid
     * intake that holds a fluid an open, engaged fluid order waits for ({@code awaitedResultFluids}), planned
     * <b>before</b> requests, supplies and stores, so the order is not starved of its result by a queue of item work.
     * The intakes are walked in member order; one with a tracked collect or reclaim, a pending retry or an awaited
     * collect less than {@link #AWAITED_COLLECT_GAP_TICKS} ago is skipped. The trip itself is the ordinary one
     * ({@link #planTankCollectFrom}), with the same bay choice, ceiling and wait reasons. Every other intake stays
     * idle-only ({@link #collectIntakeFluid}, ADR-094).
     *
     * @return whether the crane took the collect
     */
    private boolean collectAwaitedFluid(Level level, WarehouseLayout layout, StackerCraneBlockEntity crane,
            Predicate<RackPosition> reach, CraneSpeeds speeds, long now) {
        if (!crane.hasTank() || !crane.canAcceptJob())
            return false;
        for (AwaitedIntake awaited : awaitedIntakes(level, layout, now)) {
            if (reach.test(awaited.rack()) && collectAwaited(layout, crane, reach, speeds, now, awaited))
                return true;
        }
        return false;
    }

    /**
     * The several-crane form of {@link #collectAwaitedFluid}: each awaited intake goes to the nearest free crane with a
     * tank that reaches it and has room for the fluid ({@link CraneChoice}), which then leaves {@code free}. The reach
     * of the cranes left is worked out again after each trip (§8.2).
     *
     * @return whether any crane took an awaited collect
     */
    private boolean collectAwaitedForFreeCranes(Level level, WarehouseLayout layout, List<FreeCrane> free, long now) {
        List<AwaitedIntake> intakes = awaitedIntakes(level, layout, now);
        if (intakes.isEmpty())
            return false;
        boolean took = false;
        RouteTable routes = layout.routes();
        double penalty = WareworksConfig.turnPenaltyBlocks();
        for (AwaitedIntake awaited : intakes) {
            if (free.isEmpty())
                break;
            if (took)
                free.replaceAll(candidate -> freeCrane(layout, candidate.crane()));
            RackPosition rack = awaited.rack();
            List<CraneChoice.Offer> offers = new ArrayList<>(free.size());
            for (FreeCrane candidate : free) {
                StackerCraneBlockEntity crane = candidate.crane();
                CranePose pose = candidate.pose();
                long ticks = travelCost(routes, candidate.speeds()).travelTicks(pose.branch(), pose.x(), pose.y(),
                        rack.branch(), rack.x(), rack.y());
                double blocks = pose.branch() == rack.branch() ? Math.abs(pose.x() - rack.x())
                        : routes.routeBlocks(pose.branch(), pose.x(), rack.branch(), rack.x(), penalty)
                                .orElse(Double.MAX_VALUE);
                boolean eligible = crane.hasTank() && crane.canAcceptJob() && candidate.reach().test(rack)
                        && crane.tank().room(awaited.fluid()) >= 1L && ticks != TravelTimeModel.UNAVAILABLE;
                offers.add(new CraneChoice.Offer(candidate.number(), eligible, ticks, blocks));
            }
            OptionalInt chosen = CraneChoice.choose(offers);
            if (chosen.isEmpty())
                continue;
            for (int i = 0; i < free.size(); i++) {
                FreeCrane candidate = free.get(i);
                if (candidate.number() != chosen.getAsInt())
                    continue;
                if (collectAwaited(layout, candidate.crane(), candidate.reach(), candidate.speeds(), now, awaited)) {
                    free.remove(i);
                    took = true;
                }
                break;
            }
        }
        return took;
    }

    /** One awaited collect out of {@code awaited} for {@code crane}; on success the intake's gap starts. */
    private boolean collectAwaited(WarehouseLayout layout, StackerCraneBlockEntity crane,
            Predicate<RackPosition> reach, CraneSpeeds speeds, long now, AwaitedIntake awaited) {
        if (!planTankCollectFrom(layout, crane, reach, speeds, now, awaited.rack(), awaited.fluid(),
                awaited.millibuckets(), JobType.TANK_COLLECT))
            return false;
        awaitedCollectAfter.put(awaited.rack(), now + AWAITED_COLLECT_GAP_TICKS);
        return true;
    }

    /** A loaded fluid intake holding {@code millibuckets} of {@code fluid}, which an open fluid order waits for. */
    private record AwaitedIntake(RackPosition rack, FluidKey fluid, long millibuckets) {
    }

    /**
     * The loaded intakes, in member order, that hold a fluid an open, engaged fluid order waits for and may be collected
     * ahead of other work now: no tracked collect or reclaim takes from them, no retry is pending and their gap is over.
     * Nothing at all is looked up without such an order.
     */
    private List<AwaitedIntake> awaitedIntakes(Level level, WarehouseLayout layout, long now) {
        List<LocationRecord> records = controller.fluidInputStations();
        if (records.isEmpty())
            return List.of();
        Set<String> awaited = controller.awaitedResultFluids();
        if (awaited.isEmpty())
            return List.of();
        Set<RackPosition> busy = fluidSourcesInUse();
        List<AwaitedIntake> found = new ArrayList<>();
        for (LocationRecord record : records) {
            RackPosition rack = record.position();
            Long after = awaitedCollectAfter.get(rack);
            if (busy.contains(rack) || isRetryPending(rack, now) || after != null && now < after)
                continue;
            FluidIntakeBlockEntity intake = loadedIntake(level, layout, rack);
            if (intake == null || !intake.hasFluid())
                continue;
            FluidKey fluid = intake.buffer().fluid().orElseThrow();
            // A fluid with data components is no pattern's result (the landing credits nothing for it).
            if (!fluid.equals(FluidKey.of(fluid.getFluid()))
                    || !awaited.contains(PatternFluids.idOf(fluid.getFluid())))
                continue;
            found.add(new AwaitedIntake(rack, fluid, intake.buffer().millibuckets()));
        }
        return found;
    }

    /**
     * Gives free crane {@code crane} an <b>intake collect trip</b> (issue #77, ADR-094) when a fluid intake it reaches
     * holds fluid: called only for a crane the planner left without a job, so requests, supplies, output deliveries and
     * stores always come first. The intakes are walked in member order; one that already has a tracked collect (or
     * reclaim) as its source, or waits for its retry, is skipped, so two cranes never collect the same buffer.
     * <p>
     * The bay is the one this crane reaches that takes the whole buffer, else the one that takes the most, then the
     * nearest ({@code WarehouseControllerBlockEntity#tankReturnBays}, net of what is already on its way there). The trip's
     * ceiling is {@link IntakeTrip#ceiling}: the crane tank's room, the bay's room and a stock keeper's maximum
     * ({@code fluidKeeperHeadroom}); at the pump the crane takes what is there up to it, so a pipe still filling the
     * intake leaves the rest for the next trip. No bay at all ({@code WAREHOUSE_FULL}) or a maximum reached
     * ({@code AT_MAXIMUM}) is the intake's wait reason and asked again after {@link #TANK_RETURN_RETRY_TICKS}; neither
     * touches {@link #lastReason} or the back-off.
     * <p>
     * After the intakes, a fluid output that no longer wants the fluid it holds (its filter changed or was cleared)
     * gets a <b>reclaim trip</b> ({@link JobType#TANK_RECLAIM}) the same way, released tank first, then the stock, with
     * no stock keeper maximum in the ceiling ({@link #planTankCollectFrom}).
     *
     * @return whether the crane took a collect or reclaim trip
     */
    private boolean collectIntakeFluid(Level level, WarehouseLayout layout, StackerCraneBlockEntity crane,
            Predicate<RackPosition> reach, CraneSpeeds speeds, long now) {
        if (!crane.hasTank() || !crane.canAcceptJob())
            return false;
        List<LocationRecord> intakes = controller.fluidInputStations();
        List<LocationRecord> outputs = controller.fluidOutputStations();
        if (intakes.isEmpty() && outputs.isEmpty())
            return false;
        Set<RackPosition> busy = fluidSourcesInUse();
        for (LocationRecord record : intakes) {
            RackPosition rack = record.position();
            if (busy.contains(rack) || isRetryPending(rack, now) || !reach.test(rack))
                continue;
            FluidIntakeBlockEntity intake = loadedIntake(level, layout, rack);
            if (intake == null || !intake.hasFluid())
                continue;
            FluidKey fluid = intake.buffer().fluid().orElseThrow();
            if (planTankCollectFrom(layout, crane, reach, speeds, now, rack, fluid, intake.buffer().millibuckets(),
                    JobType.TANK_COLLECT))
                return true;
        }
        // Outputs whose filter changed hand their old fluid back: after the intakes, and still after all other work.
        for (LocationRecord record : outputs) {
            RackPosition rack = record.position();
            if (busy.contains(rack) || isRetryPending(rack, now) || !reach.test(rack))
                continue;
            FluidDemandStation output = loadedOutput(level, layout, rack);
            if (output == null || !output.needsReclaim())
                continue;
            Optional<FluidKey> fluid = output.reclaimFluid();
            if (fluid.isEmpty())
                continue;
            if (planTankCollectFrom(layout, crane, reach, speeds, now, rack, fluid.get(), output.heldMb(fluid.get()),
                    JobType.TANK_RECLAIM))
                return true;
        }
        return false;
    }

    /**
     * Plans one collect ({@link JobType#TANK_COLLECT}, from an intake) or reclaim ({@link JobType#TANK_RECLAIM}, from an
     * output that no longer wants its fluid) of {@code fluid} out of the fluid station at {@code rack}, which holds
     * {@code present} mB of it, for {@code crane}. The ceiling is {@link IntakeTrip#ceiling}; a reclaim passes no stock
     * keeper maximum ({@code Long.MAX_VALUE}, as a tank return does), since a maximum must never keep old fluid in an
     * output and with it the new fluid away. No bay at all or (collects only) a maximum reached is the station's wait
     * reason and asked again after {@link #TANK_RETURN_RETRY_TICKS}.
     *
     * @return whether the crane took the trip
     */
    private boolean planTankCollectFrom(WarehouseLayout layout, StackerCraneBlockEntity crane,
            Predicate<RackPosition> reach, CraneSpeeds speeds, long now, RackPosition rack, FluidKey fluid,
            long present, JobType kind) {
        long tankRoom = crane.tank().room(fluid);
        ItemKey key = bucketKeyOf(fluid);
        if (tankRoom < 1L || key == null || present < 1L)
            return false; // this crane's tank holds another fluid, or the fluid cannot be named: nothing to wait for
        long headroom = kind == JobType.TANK_RECLAIM ? Long.MAX_VALUE : controller.fluidKeeperHeadroom(fluid);
        if (headroom < 1L) {
            waitAtStation(rack, NoJobReason.AT_MAXIMUM, now);
            return false;
        }
        List<PlannerInput.TankBay<RackPosition>> bays = controller.tankReturnBays(fluid);
        if (bays.isEmpty()) {
            waitAtStation(rack, NoJobReason.WAREHOUSE_FULL, now);
            return false;
        }
        PlannerInput.TravelCost travel = travelCost(layout.routes(), speeds);
        RackPosition best = null;
        long bestRank = 0L;
        long bestRoom = 0L;
        long bestTicks = Long.MAX_VALUE;
        for (PlannerInput.TankBay<RackPosition> bay : bays) {
            RackPosition target = bay.bay();
            if (!reach.test(target))
                continue;
            long ticks = travel.travelTicks(rack.branch(), rack.x(), rack.y(), target.branch(), target.x(),
                    target.y());
            if (!TravelTimeModel.isAvailable(ticks))
                continue;
            long rank = Math.min(bay.millibuckets(), present);
            // The whole buffer first, then the most room, then the nearest.
            if (best == null || rank > bestRank || rank == bestRank && (bay.millibuckets() > bestRoom
                    || bay.millibuckets() == bestRoom && ticks < bestTicks)) {
                best = target;
                bestRank = rank;
                bestRoom = bay.millibuckets();
                bestTicks = ticks;
            }
        }
        if (best == null)
            return false; // a bay takes it, only not one this crane reaches: another crane may
        int ceiling = IntakeTrip.ceiling(tankRoom, bestRoom, headroom);
        if (ceiling < 1)
            return false;
        TransportJob<ItemKey, RackPosition> job = kind == JobType.TANK_RECLAIM
                ? TransportJob.tankReclaim(UUID.randomUUID(), rack, best, key, ceiling)
                : TransportJob.tankCollect(UUID.randomUUID(), rack, best, key, ceiling);
        track(job);
        if (!crane.assignJob(job)) {
            release(job.id());
            return false;
        }
        intakeRetry.remove(rack);
        fluidStationReasons.remove(rack);
        rememberJob(crane, job);
        controller.markChunkKeepDirty();
        return true;
    }

    /** The fluid stations a tracked collect or reclaim trip takes its fluid from: one crane per buffer. */
    private Set<RackPosition> fluidSourcesInUse() {
        Set<RackPosition> sources = new HashSet<>();
        for (TransportJob<ItemKey, RackPosition> job : tracked.values()) {
            if (job.type() == JobType.TANK_COLLECT || job.type() == JobType.TANK_RECLAIM)
                sources.add(job.source());
        }
        return sources;
    }

    private boolean isRetryPending(RackPosition rack, long now) {
        Long retry = intakeRetry.get(rack);
        return retry != null && now < retry;
    }

    /** The fluid station at {@code rack} waits for {@code reason}; asked again after {@link #TANK_RETURN_RETRY_TICKS}. */
    private void waitAtStation(RackPosition rack, NoJobReason reason, long now) {
        intakeRetry.put(rack, now + TANK_RETURN_RETRY_TICKS);
        fluidStationReasons.put(rack, reason);
    }

    @Nullable
    private static FluidIntakeBlockEntity loadedIntake(Level level, WarehouseLayout layout, RackPosition rack) {
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof FluidIntakeBlockEntity intake)
                || intake.isRemoved())
            return null;
        return intake;
    }

    @Nullable
    private static FluidDemandStation loadedOutput(Level level, WarehouseLayout layout, RackPosition rack) {
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return null;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof FluidDemandStation output) || blockEntity.isRemoved())
            return null;
        return output;
    }

    /** The filled bucket that names {@code fluid} in a crane job (ADR-093), or {@code null} when none round-trips. */
    @Nullable
    static ItemKey bucketKeyOf(FluidKey fluid) {
        net.minecraft.world.item.Item bucket = fluid.getFluid().getBucket();
        if (bucket == net.minecraft.world.item.Items.AIR)
            return null;
        ItemKey key = ItemKey.of(bucket);
        return dev.wareworks.content.fluid.FluidContainers.contents(key)
                .filter(contents -> contents.fluid().equals(fluid)).isPresent() ? key : null;
    }

    /**
     * Once per dispatch interval (issue #77): prunes the fluid stations' retries and reasons to the members, and when no
     * crane of the warehouse has a tank, names {@code NO_TANK_CRANE} as the reason of every intake that holds fluid and
     * every output whose old fluid must go back. A bounded walk over the fluid station records, and none at all for a
     * warehouse without fluid stations.
     */
    private void noteFluidStations(Level level, WarehouseLayout layout) {
        List<LocationRecord> intakes = controller.fluidInputStations();
        List<LocationRecord> outputs = controller.fluidOutputStations();
        if (intakes.isEmpty() && outputs.isEmpty() && intakeRetry.isEmpty() && fluidStationReasons.isEmpty()
                && awaitedCollectAfter.isEmpty())
            return;
        Set<RackPosition> members = new HashSet<>();
        for (LocationRecord record : intakes)
            members.add(record.position());
        for (LocationRecord record : outputs)
            members.add(record.position());
        intakeRetry.keySet().retainAll(members);
        fluidStationReasons.keySet().retainAll(members);
        awaitedCollectAfter.keySet().retainAll(members);
        if (controller.hasTankCrane()) {
            fluidStationReasons.values().removeIf(reason -> reason == NoJobReason.NO_TANK_CRANE);
            return;
        }
        for (LocationRecord record : intakes) {
            FluidIntakeBlockEntity intake = loadedIntake(level, layout, record.position());
            if (intake == null)
                continue;
            if (intake.hasFluid())
                fluidStationReasons.put(record.position(), NoJobReason.NO_TANK_CRANE);
            else
                fluidStationReasons.remove(record.position());
        }
        for (LocationRecord record : outputs) {
            FluidDemandStation output = loadedOutput(level, layout, record.position());
            if (output == null)
                continue;
            if (output.needsReclaim())
                fluidStationReasons.put(record.position(), NoJobReason.NO_TANK_CRANE);
            else
                fluidStationReasons.remove(record.position());
        }
    }

    /** Why the fluid at the fluid station at {@code rack} waits for a crane, as the last dispatch saw it (issue #77). */
    Optional<NoJobReason> fluidStationReason(RackPosition rack) {
        return Optional.ofNullable(fluidStationReasons.get(rack));
    }

    /**
     * The buffer of the fluid station at {@code rack} changed state (filled, emptied, another fluid): it is asked again
     * at the next dispatch, and a reason about its old contents is void.
     */
    void onFluidStationChanged(RackPosition rack) {
        intakeRetry.remove(rack);
        NoJobReason reason = fluidStationReasons.get(rack);
        if (reason != null && reason != NoJobReason.NO_TANK_CRANE)
            fluidStationReasons.remove(rack);
    }

    /**
     * Whether a fluid intake holds fluid a crane with a tank could collect now (issue #77): loaded, not empty, no tracked
     * collect from it, no retry pending. A bounded walk over the intake records, asked only while a crane has a tank.
     */
    private boolean hasIntakeWork(Level level, WarehouseLayout layout) {
        List<LocationRecord> intakes = controller.fluidInputStations();
        List<LocationRecord> outputs = controller.fluidOutputStations();
        if (intakes.isEmpty() && outputs.isEmpty() || !controller.hasTankCrane())
            return false;
        long now = level.getGameTime();
        Set<RackPosition> busy = fluidSourcesInUse();
        for (LocationRecord record : intakes) {
            RackPosition rack = record.position();
            if (busy.contains(rack) || isRetryPending(rack, now))
                continue;
            FluidIntakeBlockEntity intake = loadedIntake(level, layout, rack);
            if (intake != null && intake.hasFluid())
                return true;
        }
        // An output whose old fluid must go back into storage (a reclaim) is the same kind of work.
        for (LocationRecord record : outputs) {
            RackPosition rack = record.position();
            if (busy.contains(rack) || isRetryPending(rack, now))
                continue;
            FluidDemandStation output = loadedOutput(level, layout, rack);
            if (output != null && output.needsReclaim())
                return true;
        }
        return false;
    }

    /**
     * Gives free crane {@code crane} a <b>tank return trip</b> when its tank holds fluid that no trip owns (issue #70,
     * ADR-093, final review fix): a Crane Fluid Tank item fitted with fluid in it, so the dock's tank starts with fluid
     * nobody planned. Without this that fluid stayed for good (a pour only pours its own trip's amount), took the tank's
     * room and kept every line of another fluid from this crane. The trip goes to the nearest bay {@code crane} reaches
     * that takes all of it, else to the one that takes the most ({@code WarehouseControllerBlockEntity#tankReturnBays});
     * the rest is returned by the next trip. A crane no bay takes it from keeps it and is asked again after
     * {@link #TANK_RETURN_RETRY_TICKS}; meanwhile it may still pour lines of the same fluid.
     *
     * @return whether the crane took a return trip
     */
    private boolean returnTankFluid(Level level, WarehouseLayout layout, StackerCraneBlockEntity crane,
            Predicate<RackPosition> reach, CraneSpeeds speeds, long now) {
        BlockPos dock = crane.getBlockPos().immutable();
        if (!crane.hasTank() || crane.tank().isEmpty()) {
            tankReturnRetry.remove(dock);
            return false;
        }
        Long retry = tankReturnRetry.get(dock);
        if (retry != null && now < retry)
            return false;
        FluidKey fluid = crane.tank().fluid().orElseThrow();
        int millibuckets = crane.tank().millibuckets();
        // The trip's key is the fluid's filled bucket, as a tank line's is; a fluid without one cannot be named.
        net.minecraft.world.item.Item bucket = fluid.getFluid().getBucket();
        ItemKey key = bucket == net.minecraft.world.item.Items.AIR ? null : ItemKey.of(bucket);
        if (key == null || dev.wareworks.content.fluid.FluidContainers.contents(key)
                .filter(contents -> contents.fluid().equals(fluid)).isEmpty()) {
            retryTankReturn(dock, fluid, millibuckets, now);
            return false;
        }
        PlannerInput.TravelCost travel = travelCost(layout.routes(), speeds);
        CranePose pose = crane.craneState().pose();
        RackPosition best = null;
        long bestRoom = 0L;
        long bestTicks = Long.MAX_VALUE;
        for (PlannerInput.TankBay<RackPosition> bay : controller.tankReturnBays(fluid)) {
            if (!reach.test(bay.bay()))
                continue;
            RackPosition rack = bay.bay();
            long ticks = travel.travelTicks(pose.branch(), pose.x(), pose.y(), rack.branch(), rack.x(), rack.y());
            if (!TravelTimeModel.isAvailable(ticks))
                continue;
            long room = Math.min(bay.millibuckets(), millibuckets);
            // All of it first, then the nearest; short of that the most room, then the nearest.
            if (best == null || room > bestRoom || room == bestRoom && ticks < bestTicks) {
                best = rack;
                bestRoom = room;
                bestTicks = ticks;
            }
        }
        if (best == null || bestRoom < 1L) {
            retryTankReturn(dock, fluid, millibuckets, now);
            return false;
        }
        tankReturnRetry.remove(dock);
        TransportJob<ItemKey, RackPosition> job = TransportJob.tankReturn(UUID.randomUUID(), best, key,
                (int) bestRoom);
        track(job);
        if (!crane.assignJob(job)) {
            release(job.id());
            return false;
        }
        rememberJob(crane, job);
        controller.markChunkKeepDirty();
        if (tankReturns.tryLog(now))
            LOGGER.info("Stacker crane at {}: {} mB of {} in its tank belong to no trip; it takes {} mB back to the fluid "
                    + "bay at {}", dock, millibuckets, fluid, bestRoom, best);
        return true;
    }

    /** No bay takes the fluid in the tank of the crane at {@code dock} now: asked again later, logged the first time. */
    private void retryTankReturn(BlockPos dock, FluidKey fluid, int millibuckets, long now) {
        if (tankReturnRetry.put(dock, now + TANK_RETURN_RETRY_TICKS) == null)
            LOGGER.info("Stacker crane at {}: {} mB of {} in its tank belong to no trip, and no fluid bay it reaches takes "
                    + "them now; it keeps them and asks again every {} ticks", dock, millibuckets, fluid,
                    TANK_RETURN_RETRY_TICKS);
    }

    /** What one round of {@link #planOne} achieved. */
    private enum Planned {
        /** Nothing more can be planned in this dispatch. */
        NOTHING,
        /** A free crane left the round without a job; the others are asked next. */
        SKIPPED,
        /** A crane took a job. */
        ASSIGNED
    }

    /**
     * Plans one job and gives it to the nearest free crane that may do it, which then leaves {@code free}.
     *
     * @param othersBusy whether a crane of the warehouse holds a job: then what the free cranes may reach is not all
     *                   there is, so a relocation the run found nowhere for ends only if it finds nowhere with the
     *                   whole warehouse's reach either (issue #46, {@link #exhaustedEverywhere})
     */
    private Planned planOne(Level level, WarehouseLayout layout, long now, List<FreeCrane> free,
            List<RackPosition> sources, boolean retrieveOnly, boolean assigned, boolean othersBusy) {
        Predicate<RackPosition> anyFree = rack -> {
            boolean drivable = false;
            for (FreeCrane candidate : free) {
                if (candidate.reach().test(rack))
                    return true;
                drivable |= layout.routes().canDrive(candidate.pose().branch(), candidate.pose().x(),
                        rack.branch(), rack.x());
            }
            // Only a rack no free crane can drive to at all is unreachable; one another crane stands in front of
            // is simply someone else's for now (M21's goggle reason keeps its meaning, issue #14).
            if (!drivable)
                unreachableSkipped = true;
            return false;
        };
        FreeCrane planning = free.getFirst();
        unreachableSkipped = false;
        // Both runs start the arrival round robin at the same input, so the crane chosen for the first run's job is
        // planned the same work from its own point rather than the next input's (issue #14). The cursor moves on only
        // with the job that is really assigned.
        // A pour may be planned when a free crane's tank takes the line's fluid (issue #70, spec §5.5); nearest() then
        // gives it only to a tank with room for the whole trip.
        List<StackerCraneBlockEntity> pourers = new ArrayList<>(free.size());
        for (FreeCrane candidate : free)
            pourers.add(candidate.crane());
        PlanResult<ItemKey, RackPosition> result = plan(level, layout, planning, anyFree, sources, retrieveOnly,
                pourers, now);
        if (result == null)
            return Planned.NOTHING;
        if (!retrieveOnly)
            noteStoreReasons(result, assigned);
        // Only this run asks with the reach of every free crane, and only with every crane free is that the whole
        // warehouse; the re-plan below asks with one crane's reach and never ends a relocation. With another crane busy
        // the needs this run found nowhere for are asked once more with the whole warehouse's reach, or a warehouse that
        // always has one crane at work would never end an item that has nowhere better to go.
        if (!othersBusy)
            controller.onRelocationsExhausted(result.relocationReasons());
        else if (!result.relocationReasons().isEmpty())
            controller.onRelocationsExhausted(exhaustedEverywhere(level, layout, planning, result.relocationsExhausted(),
                    now));
        if (result.job().isEmpty()) {
            if (!retrieveOnly)
                arrivalCursor = result.nextArrivalCursor();
            if (!assigned)
                noJob(result, retrieveOnly, now);
            return Planned.NOTHING;
        }
        TransportJob<ItemKey, RackPosition> job = result.job().get().job();
        FreeCrane chosen = nearest(layout, free, job);
        if (chosen == null || chosen != planning) {
            // The work again, from the chosen crane's own point and with only what it may reach — or, when no
            // single free crane may serve both ends, with the first free crane's own reach.
            FreeCrane replanning = chosen == null ? planning : chosen;
            // The chosen crane pours only with a tank of its own: a tankless crane re-planning for a pour that no free
            // tank crane may serve answers NO_TANK_CRANE instead of taking it (issue #70).
            PlanResult<ItemKey, RackPosition> again = plan(level, layout, replanning, replanning.reach(), sources,
                    retrieveOnly, List.of(replanning.crane()), now);
            if (again == null)
                return Planned.NOTHING;
            if (again.job().isEmpty()) {
                if (chosen == null) {
                    free.remove(planning); // nothing this crane may do alone: the others are asked next
                    return Planned.SKIPPED;
                }
            } else {
                result = again; // the re-plan's job is the one assigned, so its cursor is the one kept
                job = again.job().get().job();
            }
            chosen = replanning;
        }
        if (!retrieveOnly) {
            arrivalCursor = result.nextArrivalCursor();
            clearStoreReason(job);
        }
        jobPlanned(result, job, retrieveOnly, now);
        track(job);
        free.remove(chosen);
        if (!chosen.crane().assignJob(job)) {
            release(job.id());
            return Planned.SKIPPED;
        }
        controller.onRelocationAssigned(job);
        rememberJob(chosen.crane(), job);
        controller.markChunkKeepDirty();
        spendPortToken(job, job.target(), job.targetKind());
        spendCollectToken(job);
        return Planned.ASSIGNED;
    }

    /**
     * Which of {@code exhausted}, the relocation needs a run found nowhere better for while another crane held a job,
     * find nowhere better with the reach the warehouse has when no crane holds one (issue #46, ADR-079): a busy crane
     * narrows what the free ones may serve, so only this answer may end an item then. One more planner run, with the
     * relocation stage alone and only these needs, made only after a run that already searched them; a need whose
     * better place is merely behind the busy crane stays open and is searched again at the next dispatch.
     */
    private Map<UUID, RelocationReason> exhaustedEverywhere(Level level, WarehouseLayout layout, FreeCrane planning,
            Set<UUID> exhausted, long now) {
        List<PlannerInput.RelocateNeed<ItemKey>> needs = new ArrayList<>();
        for (PlannerInput.RelocateNeed<ItemKey> need : controller.relocationNeeds()) {
            if (exhausted.contains(need.id()))
                needs.add(need);
        }
        if (needs.isEmpty())
            return Map.of();
        List<Predicate<RackPosition>> reaches = new ArrayList<>();
        Optional<CraneTraffic> traffic = controller.traffic();
        for (StackerCraneBlockEntity crane : controller.cranes()) {
            if (isOnTheWarehouse(layout, crane.craneState().pose())
                    && !traffic.map(t -> isStranded(t, crane)).orElse(false)
                    && !controller.isLeaving(crane.getBlockPos()))
                reaches.add(reachOf(layout, crane, true));
        }
        Predicate<RackPosition> anyCrane = rack -> {
            for (Predicate<RackPosition> reach : reaches) {
                if (reach.test(rack))
                    return true;
            }
            return false;
        };
        // The goggle reason of the run this follows is decided from what that run skipped, not this one.
        boolean skipped = unreachableSkipped;
        try {
            return planner.plan(input(level, layout, planning.crane(), List.of(), anyCrane, List.of(planning.crane()))
                    .requests(List.of()).supplies(List.of()).inputs(List.of()).collectSources(List.of())
                    .relocations(needs).build()).relocationReasons();
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(now))
                LOGGER.error("Warehouse controller at {} could not plan a job", controller.getBlockPos(), e);
            return Map.of();
        } finally {
            unreachableSkipped = skipped;
        }
    }

    /**
     * One planner run for {@code planning}'s point and speeds, with {@code reach} as what may be served and
     * {@code pourers} as the cranes whose tanks a pour trip may be planned for (issue #70).
     */
    @Nullable
    private PlanResult<ItemKey, RackPosition> plan(Level level, WarehouseLayout layout, FreeCrane planning,
            Predicate<RackPosition> reach, List<RackPosition> collectSources, boolean retrieveOnly,
            Collection<StackerCraneBlockEntity> pourers, long now) {
        PlannerInput.Builder<ItemKey, RackPosition> builder = input(level, layout, planning.crane(), collectSources,
                reach, pourers).inputCursor(arrivalCursor).relocations(controller.relocationNeeds());
        if (retrieveOnly)
            builder.inputs(List.of()).collectSources(List.of());
        try {
            return planner.plan(builder.build());
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(now))
                LOGGER.error("Warehouse controller at {} could not plan a job", controller.getBlockPos(), e);
            return null;
        }
    }

    /**
     * The free crane that takes {@code job}: of those that may serve both its source and its target, the one that gets
     * to the source soonest at its own speeds, then in fewer blocks, then the lower crane number ({@link CraneChoice}).
     * A pour trip is eligible only for a crane whose tank takes all of it now: a tank holding another fluid never is
     * (issue #70, ADR-093, spec §5.5). {@code null} when no single free crane may serve it.
     */
    @Nullable
    private FreeCrane nearest(WarehouseLayout layout, List<FreeCrane> free, TransportJob<ItemKey, RackPosition> job) {
        RouteTable routes = layout.routes();
        double penalty = WareworksConfig.turnPenaltyBlocks();
        List<CraneChoice.Offer> offers = new ArrayList<>(free.size());
        for (FreeCrane candidate : free) {
            boolean eligible = candidate.reach().test(job.source()) && candidate.reach().test(job.target())
                    && (!job.type().carriesFluid() || tankRoom(candidate.crane(), job.key()) >= job.plannedAmount());
            CranePose pose = candidate.pose();
            RackPosition source = job.source();
            long ticks = travelCost(routes, candidate.speeds()).travelTicks(pose.branch(), pose.x(), pose.y(),
                    source.branch(), source.x(), source.y());
            double blocks = pose.branch() == source.branch() ? Math.abs(pose.x() - source.x())
                    : routes.routeBlocks(pose.branch(), pose.x(), source.branch(), source.x(), penalty)
                            .orElse(Double.MAX_VALUE);
            offers.add(new CraneChoice.Offer(candidate.number(), eligible && ticks != TravelTimeModel.UNAVAILABLE,
                    ticks, blocks));
        }
        OptionalInt chosen = CraneChoice.choose(offers);
        if (chosen.isEmpty())
            return null;
        for (FreeCrane candidate : free) {
            if (candidate.number() == chosen.getAsInt())
                return candidate;
        }
        return null;
    }

    private FreeCrane freeCrane(WarehouseLayout layout, StackerCraneBlockEntity crane) {
        return new FreeCrane(crane, crane.craneNumber(), crane.craneState().pose(), crane.currentSpeeds(),
                reachOf(layout, crane));
    }

    /** Whether {@code crane} is stranded: a member whose dock a closed rail cut off. It finishes, but takes nothing. */
    private static boolean isStranded(CraneTraffic traffic, StackerCraneBlockEntity crane) {
        return traffic.member(crane.craneNumber()).map(CraneMember::stranded).orElse(false);
    }

    /**
     * What {@code crane} may serve (ADR-075 §8.2): a rack it can drive to from where it stands, and — on a warehouse
     * with several cranes — below its own mast, not beside another crane's dock and not behind a crane that has a job
     * or cannot move. For the crane of a warehouse with one crane this is exactly the reach it always had.
     */
    private Predicate<RackPosition> reachOf(WarehouseLayout layout, StackerCraneBlockEntity crane) {
        return reachOf(layout, crane, false);
    }

    /**
     * {@link #reachOf(WarehouseLayout, StackerCraneBlockEntity)}, or with {@code othersIdle} the reach {@code crane}
     * would have if no other crane held a job: what a warehouse whose cranes are all free may serve at all, which is
     * what decides whether nothing fits anywhere (issue #46). A crane whose chunk is away still counts as busy, exactly
     * as in a run with every crane free.
     */
    private Predicate<RackPosition> reachOf(WarehouseLayout layout, StackerCraneBlockEntity crane, boolean othersIdle) {
        RouteTable routes = layout.routes();
        CranePose pose = crane.craneState().pose();
        int branch = pose.branch();
        double x = pose.x();
        Optional<CraneTraffic> traffic = controller.traffic();
        TrackGraph graph = traffic.map(CraneTraffic::graph).orElse(null);
        if (traffic.isEmpty() || graph == null)
            return rack -> canDriveTo(routes, branch, x, rack);
        int number = crane.craneNumber();
        List<int[]> busy = new ArrayList<>();
        for (CraneMember member : traffic.get().members()) {
            if (member.number() == number)
                continue;
            // A crane with a job finishes it, so nobody is sent past it; an idle one moves aside instead. One whose
            // chunk is away may have a job nobody can see, so it counts as having one.
            Optional<StackerCraneBlockEntity> other = controller.craneOf(member);
            if (other.isEmpty() || (!othersIdle && other.get().currentJob().isPresent()))
                busy.add(traffic.get().settledCells(member.number()));
        }
        CraneChoice.Eligibility eligibility = CraneChoice.Eligibility.of(graph, graph.standingCells(branch, x),
                crane.mastHeight(), traffic.get().dockCell(number), graph.docks(), busy);
        return rack -> eligibility.allows(rack) && routes.canDrive(branch, x, rack.branch(), rack.x());
    }

    /**
     * The warehouse ports a crane of this warehouse is bringing a retrieve to: the targets of retrieve jobs that have
     * not delivered yet, where the target is a port, whose room is what such a trip is sized by.
     */
    private static Set<RackPosition> portsReceiving(Level level, WarehouseLayout layout,
            List<TransportJob<ItemKey, RackPosition>> jobs) {
        Set<RackPosition> ports = new HashSet<>();
        for (TransportJob<ItemKey, RackPosition> job : jobs) {
            if (job.type() == JobType.RETRIEVE && job.deliveredAmount() == 0
                    && level.isLoaded(layout.rackPos(job.target()))
                    && level.getBlockEntity(layout.rackPos(job.target())) instanceof WarehouseOutputBlockEntity)
                ports.add(job.target());
        }
        return ports;
    }

    /** The collecting ports no crane has an unpicked collect job at: one crane collects from a port at a time. */
    private static List<RackPosition> withoutCollectedPorts(List<RackPosition> sources,
            List<TransportJob<ItemKey, RackPosition>> jobs) {
        if (sources.isEmpty())
            return sources;
        Set<RackPosition> busy = new HashSet<>();
        for (TransportJob<ItemKey, RackPosition> job : jobs) {
            if (job.type() == JobType.COLLECT && !job.picked())
                busy.add(job.source());
        }
        if (busy.isEmpty())
            return sources;
        List<RackPosition> left = new ArrayList<>(sources.size());
        for (RackPosition source : sources) {
            if (!busy.contains(source))
                left.add(source);
        }
        return left;
    }

    private static List<TransportJob<ItemKey, RackPosition>> jobsOf(List<StackerCraneBlockEntity> cranes) {
        List<TransportJob<ItemKey, RackPosition>> jobs = new ArrayList<>(cranes.size());
        for (StackerCraneBlockEntity crane : cranes)
            crane.currentJob().ifPresent(jobs::add);
        return jobs;
    }

    /**
     * The job of every crane of a warehouse with several (issue #14, ADR-075 §9): read from each crane whose chunk
     * ticks, and the last one seen for a crane whose chunk is away, so its stock, its room and its share of a request
     * stay promised to it ({@link MemberJobs}). One block entity lookup per crane.
     */
    private List<TransportJob<ItemKey, RackPosition>> warehouseJobs(CraneTraffic traffic) {
        Map<BlockPos, Optional<StackerCraneBlockEntity>> cranes = readCranes(traffic);
        return memberJobs.refresh(List.copyOf(cranes.keySet()), dock -> cranes.get(dock).isPresent(),
                dock -> cranes.get(dock).flatMap(StackerCraneBlockEntity::currentJob));
    }

    /** The jobs of cranes this warehouse lists but cannot read now, because their chunks are away (issue #14). */
    private List<TransportJob<ItemKey, RackPosition>> rememberedJobsOfAbsentCranes() {
        Optional<CraneTraffic> traffic = controller.traffic();
        if (traffic.isEmpty())
            return List.of();
        Map<BlockPos, Optional<StackerCraneBlockEntity>> cranes = readCranes(traffic.get());
        return memberJobs.ofAbsent(List.copyOf(cranes.keySet()), dock -> cranes.get(dock).isPresent());
    }

    /** Every listed crane's dock, in crane order, with its block entity while it can be read. */
    private Map<BlockPos, Optional<StackerCraneBlockEntity>> readCranes(CraneTraffic traffic) {
        Map<BlockPos, Optional<StackerCraneBlockEntity>> cranes = new java.util.LinkedHashMap<>();
        for (CraneMember member : traffic.members())
            cranes.put(member.dock(), controller.craneOf(member));
        return cranes;
    }

    /** The last job seen on every crane dock, for the save (issue #14); empty for a warehouse of one crane. */
    Map<BlockPos, TransportJob<ItemKey, RackPosition>> memberJobs() {
        return memberJobs.snapshot();
    }

    /** Takes in the jobs a save remembered for the cranes of a warehouse with several (issue #14). */
    void restoreMemberJobs(Map<BlockPos, TransportJob<ItemKey, RackPosition>> jobs) {
        memberJobs.restore(jobs);
    }

    /** {@code crane} reported {@code job}: it is the job remembered for it while a warehouse has several cranes. */
    void rememberJob(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job) {
        if (controller.traffic().isPresent())
            memberJobs.remember(crane.getBlockPos().immutable(), job);
    }

    /** {@code crane} finished, gave up or lost its job: nothing is remembered for it any more. */
    void forgetJob(StackerCraneBlockEntity crane) {
        memberJobs.forget(crane.getBlockPos());
    }

    /**
     * A collect job spends the pulse token of the port it fetches <b>from</b> (M18, issue #13): a rising edge on a
     * collecting port in pulse mode is one trip, the mirror of {@link #spendPortToken} keyed on the source instead of the
     * target. Nothing happens for any other job type, for a continuous port (which holds no token) or for a job the crane
     * refused.
     * <p>
     * It is <b>not</b> spent on a reroute: a collect reroute moves items the crane already holds towards storage or an
     * input buffer, so no second trip is promised and no further edge is consumed.
     */
    private void spendCollectToken(TransportJob<ItemKey, RackPosition> job) {
        if (job.type() == JobType.COLLECT)
            controller.onPortSelected(job.source());
    }

    /**
     * A store job that really goes to an accepting warehouse port spends that port's pulse token (M17): a rising edge on
     * a port in pulse mode is one trip, and the token is spent when the job is handed out, so an edge is never turned
     * into two exports. Nothing happens for a store into storage, for a continuous port (which holds no token) or for a
     * job the crane refused.
     * <p>
     * {@code targetKind} is the kind of the target that was <b>chosen</b> and is passed in rather than re-derived from
     * {@code job}: on the reroute path the job still carries the kind of the target that <b>failed</b> (the crane's state
     * machine applies {@code TransportJob#withTarget} only when it receives the new target), so asking the job there
     * would answer {@code STORAGE} for the ordinary case — a store whose storage location filled up — and leave the port
     * armed although a whole trip was exported into it.
     */
    private void spendPortToken(TransportJob<ItemKey, RackPosition> job, RackPosition target, LocationKind targetKind) {
        if (job.type() == JobType.STORE && targetKind == LocationKind.OUTPUT)
            controller.onPortSelected(target);
    }

    /**
     * Open requests, production ingredients, buffered input items or a collecting port with something in its machine
     * exist (cheap pre-check before a planner input).
     * <p>
     * The collect half (M18, issue #13) is the <b>same list</b> the planner input is built from — gated once in
     * {@link #tick} and passed in, so the world lookups it costs are paid once per dispatch — and it is asked last, after
     * the three cheaper questions, so a warehouse with work to do never looks at it at all.
     * <p>
     * A running Warehouse Optimizer order is work as well (issue #46): one boolean, asked before any world lookup.
     *
     * @param collectSources the aisle's gated collecting ports, empty during a back-off
     */
    private boolean hasWork(Level level, WarehouseLayout layout, List<RackPosition> collectSources) {
        if (controller.openRequestCount() > 0 || !controller.supplyNeeds().isEmpty()
                || controller.hasPendingRelocation() || controller.hasFluidOutputWork())
            return true;
        for (LocationRecord input : controller.inputStations()) {
            BlockPos pos = layout.rackPos(input.position());
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseInputBlockEntity station
                    && station.hasBufferedItems())
                return true;
        }
        return !collectSources.isEmpty() || hasIntakeWork(level, layout);
    }

    /**
     * The pre-check during a "warehouse full" back-off: open requests, production ingredients, or a running Warehouse
     * Optimizer order (issue #46). A relocation is no arrival, so the back-off does not hold it back; it frees the very
     * places an overflow fills, and it re-arms the back-off itself when it is planned beside a full input.
     */
    private boolean hasBackoffWork() {
        // A fluid output's delivery takes fluid out of storage (issue #77): a full warehouse must not hide it.
        return controller.openRequestCount() > 0 || !controller.supplyNeeds().isEmpty()
                || controller.hasPendingRelocation() || controller.hasFluidOutputWork();
    }

    /** The production lines, then the fluid outputs' needs (issue #77): the planner's supply list. */
    private List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> supplies() {
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> production = controller.supplyNeeds();
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> outputs = controller.fluidOutputNeeds();
        if (outputs.isEmpty())
            return production;
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> all = new ArrayList<>(production);
        all.addAll(outputs);
        return all;
    }

    private PlannerInput.Builder<ItemKey, RackPosition> input(Level level, WarehouseLayout layout,
            StackerCraneBlockEntity dock, List<RackPosition> collectSources) {
        return input(level, layout, dock, collectSources, reachOf(layout, dock), List.of(dock));
    }

    /**
     * The planner input for {@code dock}'s point and speeds, with {@code reach} deciding which racks may be served
     * besides being loaded and {@code pourers} the cranes whose tanks may serve a pour of this run (issue #70).
     */
    private PlannerInput.Builder<ItemKey, RackPosition> input(Level level, WarehouseLayout layout,
            StackerCraneBlockEntity dock, List<RackPosition> collectSources, Predicate<RackPosition> reach,
            Collection<StackerCraneBlockEntity> pourers) {
        CranePose pose = dock.craneState().pose();
        long now = level.getGameTime();
        int craneBranch = pose.branch();
        double craneX = pose.x();
        // The corners are derived once for the whole pass: every candidate asks two route questions, and a route
        // question starts by walking the branch pairs for the blocks they share (M21 review fix).
        RouteTable routes = layout.routes();
        unreachableSkipped = false;
        // How much of an item a storage location is estimated to take, from the index snapshots. Built once per run,
        // because the planner asks it per storage candidate per key.
        JobPlanner.InsertEstimate<ItemKey, RackPosition> snapshots =
                JobPlanner.InsertEstimate.fromSnapshots(controller.stockIndex(), ItemKey::getMaxStackSize);
        // Whether a filled container is awaited as an item (ADR-089 amendment), worked out once per key and planner
        // input and only when a fluid bay is a candidate for it. A reroute builds its input with the job's own
        // reservation released, so the containers in the head never count as already on their way.
        Map<ItemKey, Boolean> awaited = new HashMap<>();
        return PlannerInput.builder(controller.stockIndex(), ledgerView)
                .crane(craneBranch, craneX, pose.y())
                .speeds(dock.currentSpeeds())
                // What driving really costs on these rails: the blocks of the route plus one turn penalty per corner
                // (M21, ADR-033). On a warehouse of one aisle every route is one leg with no turn, so this is literally
                // the formula the planner always used.
                .travel(travelCost(routes, dock.currentSpeeds()))
                .transferTicks(Math.max(0, WareworksConfig.transferTicks()))
                .carryLimit(InventoryGrabber::carryLimitFor)
                .itemType(ItemKey::getItem)
                .requests(openRequests(layout))
                // The fluid outputs' deliveries after the production lines, and their stock refills last of all (issue
                // #77, ADR-094): the planner serves supply needs in list order.
                .supplies(supplies())
                .storageLocations(storageLocations())
                .inputs(positions(controller.inputStations()))
                .outputs(rerouteOutputs())
                .inputBuffers(rack -> inputBuffer(level, layout, rack))
                // A rack on an aisle the crane cannot drive to is skipped exactly like one in an unloaded chunk, so no
                // job is ever planned towards a place the machine cannot physically reach (ADR-033). With several
                // cranes it is what any free crane may serve (issue #14).
                .available(rack -> reach.test(rack) && isLoaded(level, layout, rack))
                // A fluid bay is the one storage location whose room is not an item question at all: it holds no items,
                // so its snapshot has zero slots and the snapshot estimate answers 0 — which would drop it before any
                // live call, exactly as it rightly drops a warehouse interface whose chest was taken away. The two
                // report the same empty snapshot for opposite reasons, so the bay is told apart by what it IS (M30
                // step 9, D6) and answers "unknown, ask the live inventory"; the live call then measures the container
                // and the room together, all or nothing (TransferContexts' FluidBayContext#simulateInsert).
                .insertEstimate((rack, key) -> controller.takesFluidContainers(rack)
                        ? JobPlanner.UNKNOWN_CAPACITY : snapshots.estimateInsertable(rack, key))
                // And the other half of what a fluid bay is: it takes a carry WHOLE or not at all, because the
                // containers are exchanged and a handling head holds one item key (TransferContext#exchange). The
                // store plan sizes a job by what the bay answers and is unaffected; a REROUTE has a fixed amount in
                // the head already, so the planner must not offer a bay part of it — the crane would arrive, be
                // refused and be sent to the next bay, and with two of them that never ends (M30 review fix).
                .allOrNothing(controller::takesFluidContainers)
                // And what it holds is no item either: the item index counts nothing at a bay, so without this a bay full
                // of water and an empty one are alike to the planner and the nearer one wins, which spreads one fluid
                // over several bays (issue #60, ADR-088 D1).
                .heldAsContents(controller::fluidHeldFor)
                // And it keeps no item: a filled container something is waiting for is never taken to a bay, on any path
                // that stores (ADR-089 amendment).
                .keptAsItem((rack, key) -> controller.takesFluidContainers(rack)
                        && awaited.computeIfAbsent(key, controller::awaitsAsItem))
                // A fluid bay is never where a relocation goes, planned or rerouted (issue #46, ADR-079): it takes a
                // filled container by draining it, which would turn a relocated item into fluid. The rest of the
                // strictly-better rule is the planner's own (RelocationRule).
                .relocateTarget((rack, key) -> !controller.takesFluidContainers(rack))
                // A retrieve into a warehouse port carries at most what the port takes when the trip is planned, and
                // only sets off for the whole trip or a full stack of it (M27, issue #18, ADR-065). Only this crane ever
                // puts items into a port and a port's buffer never shrinks while the world runs, so its room can only
                // grow until the drop and the crane never waits in front of one (an older trip that finds less room is
                // sent back into storage by CraneExecution's drop gate). A terminal is left out on purpose: a craft
                // puts remainders into its buffer after the plan. Asked only for the target of a retrieve the planner
                // already found loaded, so it is one block entity lookup beside the live simulation that follows it.
                .roomBound(rack -> level.getBlockEntity(layout.rackPos(rack)) instanceof WarehouseOutputBlockEntity)
                .stackSize(ItemKey::getMaxStackSize)
                // Store filters decide before the estimate and before any live call, so a location that may not take the
                // item costs neither a live simulation nor a remembered refusal (ADR-021).
                .storeFilter(controller::storeFilterMatch)
                // The player's storage priority, from the same cache: when storing it orders only the locations the
                // filter, consolidation and item-type grouping left equal, higher first (ADR-028); when taking out of
                // storage (retrieve, supply, fill) it is the first key, lowest first (issue #47, ADR-078).
                .storePriority(controller::storePriorityAt)
                // The aisle's accepting ports, already gated: direction, redstone and the pulse token are applied here,
                // so the planner only ranks them (M17, ADR-029). An aisle of plain outputs answers an empty list without
                // touching the world, which is what makes it the pre-M17 planner input literally.
                .ports(controller.acceptingPorts())
                .portRank(controller::portRankAt)
                // The aisle's collecting ports, gated the same way (M18, issue #13): direction, redstone, the pulse
                // token, both chunks, the port's own filter and "never an inventory this aisle already indexes" are applied
                // by the controller, and the snapshots come from its throttled collect cache — so the planner never reads
                // the world and a warehouse without a collecting port hands it an empty list without touching one.
                .collectSources(collectSources)
                .collectBuffers(controller::collectBuffer)
                // A stock rule's maximum decides even earlier, per item type instead of per location: one lookup that
                // costs nothing while no rule governs the key (M15, issue #3).
                .storeHeadroom(controller::storeHeadroom)
                // Recipe Selector quarantine (ADR-085, I7): a selector station's own return input stores only what the
                // station makes; anything else stays in it for the player to see. Free without a selector station.
                .storeHeld(controller::storeHeld)
                // Package mode (issue #40, E3): an empty rack bay without a Package Filter takes no box, on every path that
                // stores into a location. One config read and nothing else while the mode is off.
                .storeExcluded(controller::packageModeExcludes)
                .insertRefused((rack, key) -> insertRefusals.isRefused(rack, key, now))
                .extractRefused((rack, key) -> extractRefusals.isRefused(rack, key, now))
                .liveExtract((rack, key, max) -> simulate(level, layout, rack, true, key, max, now))
                // A fluid rule's maximum bounds what a bay is told to take (M31, issue #21, ADR-073): after the live
                // call and outside it, so a capped bay is never remembered as one that refused the container. A bay at
                // the cap answers 0 and the planner shelves the container as an item, all-or-nothing included.
                .liveInsert((rack, key, amount) -> {
                    int live = simulate(level, layout, rack, false, key, amount, now);
                    return live > 0 && controller.takesFluidContainers(rack)
                            ? Math.min(live, controller.fluidContainerHeadroom(key)) : live;
                })
                // What fill trips can be made of (M31, issue #21, ADR-073): only ever asked for a fill request, so a
                // warehouse without one never builds the fill ledger here.
                .fillSupply(fillSupply(level, layout))
                // What pour trips can be made of (issue #70, ADR-093): only ever asked for a tank line or a pour reroute,
                // so a warehouse without one builds no pour ledger here.
                .tankSupply(tankSupply(pourers));
    }

    /**
     * The tank side of a planner input (issue #70, ADR-093): whether a crane with a tank serves this run, the most a
     * tank of {@code pourers} takes of a line's fluid now (none for a tank holding another fluid, spec §5.5), the bays
     * holding a line's fluid net of every reservation (bucket fills of {@link FillLedger#reservedAtBay} and pours of
     * {@link PourLedger#reservedAtBay}), a station compartment's room net of the pours already on their way to it, and
     * the bays a leftover may be pumped back into. Both ledgers are built once, the first time they are asked.
     */
    private PlannerInput.TankSupply<ItemKey, RackPosition> tankSupply(Collection<StackerCraneBlockEntity> pourers) {
        boolean canPour = false;
        for (StackerCraneBlockEntity crane : pourers)
            canPour |= crane.hasTank();
        boolean anyTank = canPour;
        return new PlannerInput.TankSupply<>() {
            @Nullable
            private FillLedger<ItemKey, FluidKey, RackPosition> fills;
            @Nullable
            private PourLedger<ItemKey, FluidKey, RackPosition> pours;

            private PourLedger<ItemKey, FluidKey, RackPosition> pours() {
                if (pours == null)
                    pours = controller.pourLedger();
                return pours;
            }

            @Override
            public boolean canPour() {
                return anyTank;
            }

            @Override
            public long tankRoom(ItemKey key) {
                long most = 0L;
                for (StackerCraneBlockEntity crane : pourers)
                    most = Math.max(most, CraneDispatch.this.tankRoom(crane, key));
                return most;
            }

            @Override
            public List<PlannerInput.TankBay<RackPosition>> bays(ItemKey key) {
                Optional<FluidKey> fluid = fluidOf(key);
                if (fluid.isEmpty())
                    return List.of();
                if (fills == null)
                    fills = controller.fillLedger();
                List<PlannerInput.TankBay<RackPosition>> bays = new ArrayList<>();
                for (LocationCount<RackPosition> entry : controller.fluidStockIndex().locationsOf(fluid.get())) {
                    long free = entry.count() - fills.reservedAtBay(entry.location())
                            - pours().reservedAtBay(entry.location());
                    if (free > 0)
                        bays.add(new PlannerInput.TankBay<>(entry.location(), free));
                }
                return bays;
            }

            @Override
            public long stationRoom(RackPosition station, ItemKey key) {
                Optional<FluidKey> fluid = fluidOf(key);
                return fluid.isEmpty() ? 0L : controller.tankStationRoom(station, fluid.get(), pours());
            }

            @Override
            public long inFlight(UUID line) {
                return pours().inFlight(line);
            }

            @Override
            public List<PlannerInput.TankBay<RackPosition>> returnBays(ItemKey key) {
                return fluidOf(key).map(controller::tankReturnBays).orElse(List.of());
            }

            private Optional<FluidKey> fluidOf(ItemKey key) {
                return controller.fillRecipe(key).map(FillLedger.Recipe::fluid);
            }
        };
    }

    /**
     * How many millibuckets of the fluid of fluid line key {@code key} {@code crane}'s tank takes now (issue #70, spec
     * §5.5): 0 without a tank, for a key that is no fluid line's, or while the tank holds another fluid.
     */
    private long tankRoom(StackerCraneBlockEntity crane, ItemKey key) {
        if (!crane.hasTank())
            return 0L;
        return controller.fillRecipe(key).map(recipe -> (long) crane.tank().room(recipe.fluid())).orElse(0L);
    }

    /**
     * Whether a crane with a tank of this warehouse reaches production station {@code station} and one of {@code bays}
     * (issue #70, ADR-093): the route rule of a new fluid line. Any tank crane counts, turning or not, busy or not —
     * power and work decide when the line is served, not which route it takes — with the reach it would have if no
     * other crane held a job.
     */
    boolean tankCraneReaches(Level level, WarehouseLayout layout, RackPosition station,
            Collection<RackPosition> bays) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(bays, "bays");
        if (bays.isEmpty())
            return false;
        Optional<CraneTraffic> traffic = controller.traffic();
        for (StackerCraneBlockEntity crane : controller.cranes()) {
            if (!crane.hasTank() || !isOnTheWarehouse(layout, crane.craneState().pose())
                    || traffic.map(t -> isStranded(t, crane)).orElse(false))
                continue;
            Predicate<RackPosition> reach = reachOf(layout, crane, true);
            if (!reach.test(station))
                continue;
            for (RackPosition bay : bays) {
                if (reach.test(bay))
                    return true;
            }
        }
        return false;
    }

    /**
     * Whether a crane with a tank of this warehouse reaches one of {@code intakes} and one of {@code bays} (issue #83,
     * ADR-097): whether made fluid could ever be collected at a Fluid Intake and land in a bay, which is the only way a
     * fluid order completes (ADR-096 D2). Built like {@link #tankCraneReaches}: any tank crane counts, turning or not,
     * busy or not, on the warehouse and not stranded, with the reach it would have if no other crane held a job.
     */
    boolean tankCraneCollects(Level level, WarehouseLayout layout, Collection<RackPosition> intakes,
            Collection<RackPosition> bays) {
        Objects.requireNonNull(intakes, "intakes");
        Objects.requireNonNull(bays, "bays");
        if (intakes.isEmpty() || bays.isEmpty())
            return false;
        Optional<CraneTraffic> traffic = controller.traffic();
        for (StackerCraneBlockEntity crane : controller.cranes()) {
            if (!crane.hasTank() || !isOnTheWarehouse(layout, crane.craneState().pose())
                    || traffic.map(t -> isStranded(t, crane)).orElse(false))
                continue;
            Predicate<RackPosition> reach = reachOf(layout, crane, true);
            if (intakes.stream().anyMatch(reach) && bays.stream().anyMatch(reach))
                return true;
        }
        return false;
    }

    /**
     * Whether a crane with a tank could take a pour of {@code fluid} to production station {@code station} right now
     * (issue #70, ADR-093, final review fix): it can take a job, stands on this warehouse and is neither stranded nor
     * leaving, its tank takes {@code fluid} (empty, or holding that fluid with room left), and with its reach as it is now
     * it reaches the station and one of {@code bays}. What {@code WarehouseControllerBlockEntity#tankWaits} asks per line:
     * a free tank crane that holds another fluid, or cannot reach this station while the one that can is busy, serves
     * nothing, so the line's wait is planned.
     */
    boolean freeTankCraneServes(WarehouseLayout layout, RackPosition station, FluidKey fluid,
            Collection<RackPosition> bays) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(bays, "bays");
        if (bays.isEmpty())
            return false;
        Optional<CraneTraffic> traffic = controller.traffic();
        for (StackerCraneBlockEntity crane : controller.cranes()) {
            if (!crane.hasTank() || crane.tank().room(fluid) < 1 || !crane.canAcceptJob()
                    || !isOnTheWarehouse(layout, crane.craneState().pose())
                    || traffic.map(t -> isStranded(t, crane)).orElse(false)
                    || controller.isLeaving(crane.getBlockPos()))
                continue;
            Predicate<RackPosition> reach = reachOf(layout, crane);
            if (!reach.test(station))
                continue;
            for (RackPosition bay : bays) {
                if (reach.test(bay))
                    return true;
            }
        }
        return false;
    }

    /**
     * The fill side of a planner input (M31, issue #21, ADR-073): a filled key's recipe from the controller's memo, the
     * bays holding its fluid from the parallel fluid index — each with the whole containers it can still give once the
     * fill trips already on their way to it and the pour trips that have not pumped there yet are taken off
     * ({@link FillLedger#reservedAtBay}, {@link PourLedger#reservedAtBay}) — and a bay's live
     * {@code simulateFill}. The fill ledger is built once, the first time a fill request asks for bays.
     */
    private PlannerInput.FillSupply<ItemKey, RackPosition> fillSupply(Level level, WarehouseLayout layout) {
        return new PlannerInput.FillSupply<>() {
            @Nullable
            private FillLedger<ItemKey, FluidKey, RackPosition> fills;
            @Nullable
            private PourLedger<ItemKey, FluidKey, RackPosition> pours;

            @Override
            public Optional<PlannerInput.FillRecipe<ItemKey>> recipe(ItemKey filledKey) {
                return controller.fillRecipe(filledKey)
                        .map(recipe -> new PlannerInput.FillRecipe<>(recipe.emptyKey(), recipe.millibuckets()));
            }

            @Override
            public List<PlannerInput.FillBay<RackPosition>> bays(ItemKey filledKey) {
                Optional<FillLedger.Recipe<ItemKey, FluidKey>> recipe = controller.fillRecipe(filledKey);
                if (recipe.isEmpty())
                    return List.of();
                if (fills == null)
                    fills = controller.fillLedger();
                if (pours == null)
                    pours = controller.pourLedger();
                List<PlannerInput.FillBay<RackPosition>> bays = new ArrayList<>();
                for (LocationCount<RackPosition> entry : controller.fluidStockIndex().locationsOf(recipe.get().fluid())) {
                    // A pour trip that has not pumped yet holds its millibuckets at the bay as well (issue #70, ADR-093
                    // D6): a fill and a pour never promise the same millibucket twice.
                    long free = entry.count() - fills.reservedAtBay(entry.location())
                            - pours.reservedAtBay(entry.location());
                    long whole = free / recipe.get().millibuckets();
                    if (whole > 0)
                        bays.add(new PlannerInput.FillBay<>(entry.location(), (int) Math.min(Integer.MAX_VALUE, whole)));
                }
                return bays;
            }

            @Override
            public int liveFill(RackPosition bay, ItemKey emptyKey, int amount) {
                return simulateFill(level, layout, bay, emptyKey, amount);
            }

            // Both answers are memoised per planner input: a blocked line asks again at every dispatch attempt, and
            // each is an order scan (and the first a buffer read).
            private final Map<RackPosition, Integer> held = new HashMap<>();
            private final Map<RackPosition, List<UUID>> lines = new HashMap<>();

            @Override
            public int heldAtStation(RackPosition station) {
                return held.computeIfAbsent(station, controller::fluidContainersHeldAt);
            }

            @Override
            public java.util.Collection<UUID> fluidLinesAt(RackPosition station) {
                return lines.computeIfAbsent(station, controller::openFluidLinesAt);
            }
        };
    }

    /** One live {@code simulateFill} at a fluid bay; 0 for anything that is not an available bay. */
    private int simulateFill(Level level, WarehouseLayout layout, RackPosition bay, ItemKey emptyKey, int amount) {
        if (amount < 1 || controller.kindAt(bay).orElse(null) != LocationKind.STORAGE)
            return 0;
        TransferContexts.Resolution resolution = TransferContexts.resolve(level, layout.branch(bay.branch()), bay,
                LocationKind.STORAGE);
        if (!resolution.isAvailable())
            return 0;
        try {
            return resolution.context().orElseThrow().simulateFill(emptyKey, amount);
        } catch (RuntimeException e) {
            if (simulationFailures.tryLog(level.getGameTime()))
                LOGGER.warn("Warehouse controller at {} could not simulate a fill at {}", controller.getBlockPos(), bay,
                        e);
            return 0;
        }
    }

    /**
     * Whether the machine really stands on an aisle of this warehouse. A pose naming an aisle the warehouse no longer
     * has is not planned for at all ({@link NoJobReason#UNREACHABLE}); the crane puts itself back onto the aisle at
     * the dock on one of its next ticks (M21 review fix, ADR-033).
     */
    private static boolean isOnTheWarehouse(WarehouseLayout layout, CranePose pose) {
        return pose.branch() >= 0 && pose.branch() < layout.branchCount();
    }

    /**
     * What the planner is told a trip costs: the route's blocks plus {@code crane.turnPenaltyBlocks} per quarter turn,
     * in the same tick formula a straight aisle always used ({@link TravelTimeModel#travelAlongTicks}).
     * <p>
     * Two racks equally far away by number are therefore <b>not</b> equally far away when one of them is round a
     * corner, which is physically honest and is what keeps the crane from criss-crossing a bent warehouse. A pair with
     * no route at all answers {@link TravelTimeModel#UNAVAILABLE}; such a rack is already dropped by
     * {@link PlannerInput#available()}, so that answer is the second of two independent refusals rather than the only
     * one.
     * <p>
     * A pair on <b>one</b> aisle takes the old formula directly, without building a route at all: that is the whole of
     * a warehouse that does not bend, and the planner asks this ten times per candidate.
     */
    private static PlannerInput.TravelCost travelCost(RouteTable routes, CraneSpeeds speeds) {
        double penalty = WareworksConfig.turnPenaltyBlocks();
        return (fromBranch, fromX, fromY, toBranch, toX, toY) -> {
            if (fromBranch == toBranch)
                return TravelTimeModel.travelTicks(speeds, fromX, fromY, toX, toY);
            OptionalDouble blocks = routes.routeBlocks(fromBranch, fromX, toBranch, toX, penalty);
            if (blocks.isEmpty())
                return TravelTimeModel.UNAVAILABLE;
            return TravelTimeModel.travelAlongTicks(speeds, blocks.getAsDouble(), fromY, toY);
        };
    }

    /**
     * Whether the crane standing at {@code (craneBranch, craneX)} can drive to a rack at all, remembering when it
     * could not: a warehouse whose rails were cut has racks it still knows, addresses and lists, and a player who
     * looks at the controller has to be told <b>that</b> rather than "not in stock"
     * ({@link NoJobReason#UNREACHABLE}).
     * <p>
     * Asked from the crane's own <b>point</b> and not from its branch index, so that the controller and the machine
     * mean the same thing by "it can get there" ({@link RouteTable#canDrive}, M21 review fix). A branch that a broken
     * rail made shorter than the crane's position still exists and is still joined to its neighbours, so the
     * branch-only question would plan a trip the machine then stands still on.
     */
    private boolean canDriveTo(RouteTable routes, int craneBranch, double craneX, RackPosition rack) {
        if (routes.canDrive(craneBranch, craneX, rack.branch(), rack.x()))
            return true;
        unreachableSkipped = true;
        return false;
    }

    /** Open requests whose destination is an output station of this aisle, oldest first. */
    private List<PlannerInput.OpenRequest<ItemKey, RackPosition>> openRequests(WarehouseLayout layout) {
        List<PlannerInput.OpenRequest<ItemKey, RackPosition>> result = new ArrayList<>();
        for (RetrievalRequest<ItemKey, BlockPos> request : controller.openRequests()) {
            Optional<RackPosition> output = controller.rackOf(request.destination());
            if (output.isEmpty() || controller.kindAt(output.get()).orElse(null) != LocationKind.OUTPUT
                    || request.remaining() < 1 || busyPorts.contains(output.get()))
                continue;
            result.add(new PlannerInput.OpenRequest<>(request.id(), request.key(), request.remaining(), output.get(),
                    request.kind()));
        }
        return result;
    }

    /**
     * Output stations the planner may use as the last resort for retrieve leftovers ({@code PlannerInput#outputs}), i.e.
     * every output that is <b>not</b> an accepting warehouse port (M17, issue #12). An accepting port must never receive
     * items somebody requested: what leaves through a port has to be surplus the warehouse chose not to keep. A port that
     * requests, and a warehouse terminal (ADR-018), are ranked as before.
     */
    private List<RackPosition> rerouteOutputs() {
        List<RackPosition> result = new ArrayList<>();
        for (LocationRecord record : controller.outputStations()) {
            // A collecting port answers rank 0 like a requesting one (so that nothing can ever export through it), so it
            // is excluded by direction here: it takes no deliveries at all (M18, issue #13).
            if (controller.portRankAt(record.position()) == PortSettings.REQUEST_RANK
                    && !controller.isCollectingPort(record.position()))
                result.add(record.position());
        }
        return result;
    }

    /** Storage locations in index order, one per inventory (aliases of a shared inventory are skipped). */
    private List<RackPosition> storageLocations() {
        List<RackPosition> result = new ArrayList<>();
        for (LocationRecord record : controller.storageLocations()) {
            if (!controller.isStorageAlias(record.position()))
                result.add(record.position());
        }
        return result;
    }

    private static List<RackPosition> positions(List<LocationRecord> records) {
        List<RackPosition> result = new ArrayList<>(records.size());
        for (LocationRecord record : records)
            result.add(record.position());
        return result;
    }

    private static InventorySnapshot<ItemKey> inputBuffer(Level level, WarehouseLayout layout, RackPosition rack) {
        BlockPos pos = layout.rackPos(rack);
        if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseInputBlockEntity station
                && !station.isRemoved())
            return station.bufferedItems();
        return InventorySnapshot.empty();
    }

    /** Whether a location (and for storage its inventory) is in a loaded chunk; the live calls check the rest. */
    private boolean isLoaded(Level level, WarehouseLayout layout, RackPosition rack) {
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return false;
        return controller.kindAt(rack).orElse(null) != LocationKind.STORAGE
                || level.isLoaded(pos.relative(layout.sideDirection(rack)));
    }

    /**
     * One live simulation. A storage location that gives nothing (gone, no inventory, full, restricted, or failing) is
     * remembered as refusing {@code key} in that direction; an unloaded one is not.
     */
    private int simulate(Level level, WarehouseLayout layout, RackPosition rack, boolean extract, ItemKey key, int amount,
            long now) {
        Optional<LocationKind> kind = controller.kindAt(rack);
        if (kind.isEmpty() || amount < 1)
            return 0;
        TransferContexts.Resolution resolution = TransferContexts.resolve(level, layout.branch(rack.branch()), rack,
                kind.get());
        int result = 0;
        if (resolution.isAvailable()) {
            try {
                result = extract ? resolution.context().orElseThrow().simulateExtract(key, amount)
                        : resolution.context().orElseThrow().simulateInsert(key, amount);
            } catch (RuntimeException e) {
                if (simulationFailures.tryLog(now))
                    LOGGER.warn("Warehouse controller at {} could not simulate a transfer at {}",
                            controller.getBlockPos(), rack, e);
            }
        }
        if (result <= 0 && kind.get() == LocationKind.STORAGE
                && resolution.status() != TransferContexts.Status.UNLOADED)
            (extract ? extractRefusals : insertRefusals).record(rack, key, now);
        return result;
    }

    // --- reservations and reports --------------------------------------------------------------------------------

    /** Rebuilds the reservations from the crane's current job (adoption and drift correction). */
    void adopt(Optional<TransportJob<ItemKey, RackPosition>> craneJob) {
        adopt(craneJob.map(List::of).orElse(List.of()));
    }

    /**
     * Rebuilds the reservations from the jobs of every crane of the warehouse (issue #14, ADR-075 §9): a warehouse of
     * several cranes adopts all of them, so no two jobs ever promise the same stock or room.
     */
    void adoptAll() {
        Optional<CraneTraffic> traffic = controller.traffic();
        adopt(traffic.isPresent() ? warehouseJobs(traffic.get()) : jobsOf(controller.cranes()));
    }

    private void adopt(List<TransportJob<ItemKey, RackPosition>> jobs) {
        if (jobs.isEmpty()) {
            if (!ledger.isEmpty())
                ledger.clear();
            tracked.clear();
            return;
        }
        ledger.restoreFrom(jobs);
        tracked.clear();
        for (TransportJob<ItemKey, RackPosition> job : jobs) {
            tracked.put(job.id(), job);
            detachUnknownRequest(job);
        }
    }

    /** Re-tracks a reported job (its reservations follow its stage). */
    void track(TransportJob<ItemKey, RackPosition> job) {
        ledger.track(job);
        tracked.put(job.id(), job);
        detachUnknownRequest(job);
    }

    void release(UUID jobId) {
        refusedAtBay.remove(jobId);
        ledger.releaseJob(jobId);
        tracked.remove(jobId);
    }

    /**
     * A job whose owner is gone no longer backs anything: its reservations stop counting towards that owner. The owner
     * is a retrieval request for a {@code RETRIEVE} job and a production order's ingredient line for a {@code SUPPLY}
     * job, so both are asked for here ({@code WarehouseControllerBlockEntity#hasOpenJobOwner}).
     */
    private void detachUnknownRequest(TransportJob<ItemKey, RackPosition> job) {
        job.requestId().filter(id -> !controller.hasOpenJobOwner(id)).ifPresent(ledger::detachRequest);
    }

    /**
     * Requests were cancelled: their reservations no longer back a request, and a crane job serving one of them is
     * cancelled (aborted before the pick, rerouted after it; its reports release the reservations).
     */
    void onRequestsCancelled(Collection<RetrievalRequest<ItemKey, BlockPos>> cancelled) {
        if (cancelled.isEmpty())
            return;
        Set<UUID> ids = new HashSet<>();
        for (RetrievalRequest<ItemKey, BlockPos> request : cancelled)
            ids.add(request.id());
        onOwnersCancelled(ids);
    }

    /**
     * Request {@code id} was reduced and now waits for only {@code remaining} items, without counting anything as
     * delivered — an asker gave its own share of a merged request back (issue #24, ADR-062), or production could not
     * keep a promise. A crane job planned for more than that, which has <b>not picked yet</b>, is cancelled: it aborts
     * before the pick, its report releases its reservations, and the next plan takes only what is still wanted. Without
     * this the crane picked and delivered the share that had just been given back — a player whose click a list order
     * had merged into got the cancelled order's items as well.
     * <p>
     * A job that has picked already keeps its items and delivers them, and they count towards what is left
     * ({@code WarehouseControllerBlockEntity#onCraneDelivered}): taking items back off a carrying crane would be a
     * reroute of its own, and the items have already left the racks.
     */
    void onRequestReduced(UUID id, int remaining) {
        // Every crane of the warehouse: a request can be served by several at once (issue #14), so what counts is what
        // all of them together are bringing, the held items of a crane that picked and the planned ones of one that has
        // not.
        long coming = 0;
        List<StackerCraneBlockEntity> cancellable = new ArrayList<>();
        for (StackerCraneBlockEntity dock : controller.cranes()) {
            Optional<TransportJob<ItemKey, RackPosition>> job = dock.currentJob()
                    .filter(found -> found.requestId().filter(id::equals).isPresent());
            if (job.isEmpty())
                continue;
            coming += job.get().picked() ? job.get().heldAmount() : job.get().plannedAmount();
            if (!job.get().picked())
                cancellable.add(dock);
        }
        // A crane whose chunk is away cannot be told anything; what it brings still counts.
        for (TransportJob<ItemKey, RackPosition> job : rememberedJobsOfAbsentCranes()) {
            if (job.requestId().filter(id::equals).isPresent())
                coming += job.picked() ? job.heldAmount() : job.plannedAmount();
        }
        if (coming <= remaining)
            return;
        // The largest unpicked trips first, then by crane number, until no more is coming than is still wanted. With
        // one crane this cancels exactly the one trip planned for more than is left, as before.
        cancellable.sort(Comparator.comparingInt((StackerCraneBlockEntity dock) -> dock.currentJob().orElseThrow()
                .plannedAmount()).reversed().thenComparingInt(StackerCraneBlockEntity::craneNumber));
        for (StackerCraneBlockEntity dock : cancellable) {
            if (coming <= remaining)
                break;
            TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
            if (dock.cancelJob(job.id()))
                coming -= job.plannedAmount();
        }
    }

    /**
     * The owners named by {@code ids} are gone: cancelled retrieval requests, or the ingredient lines of a production
     * order that was cancelled, timed out or lost its station. Their reservations stop backing anything, and a crane
     * job working for one of them is cancelled — aborted before the pick, its held items rerouted back into storage
     * after it.
     * <p>
     * The production path needs this exactly as much as the request path does: without it the crane finished the trip
     * of an order that had already ended and dropped the ingredients into the machine's buffer, where the player's
     * funnel fed them to a machine for an order nobody was waiting on any more
     * ({@code docs/warehouse-system.md} §3.5.4).
     */
    void onOwnersCancelled(Set<UUID> ids) {
        if (ids.isEmpty())
            return;
        for (UUID id : ids)
            ledger.detachRequest(id);
        for (StackerCraneBlockEntity dock : controller.cranes()) {
            dock.currentJob()
                    .filter(job -> job.requestId().filter(ids::contains).isPresent())
                    .ifPresent(job -> dock.cancelJob(job.id()));
        }
    }

    /**
     * Owner {@code old} lives on as {@code now} and still takes up to {@code keepMb} of what is on its way (issue #84,
     * ADR-098 D8: a Fluid Output renewed its demand id while keeping its pending fluid). The cranes' jobs serving
     * {@code old} move to {@code now}, the trips that already hold fluid first, while what they bring fits into
     * {@code keepMb}; a job that does not fit is cancelled as {@link #onOwnersCancelled} would (it would wait at an
     * output that never takes it). Without this the trip was cancelled, its fluid poured back into a bay, and the
     * output's pending fluid counted nothing on its way, so a second production order started for it.
     * <p>
     * A crane whose chunk is away cannot be told anything: its job is left for {@link #onOwnersCancelled}.
     */
    void onOwnerRebound(UUID old, UUID now, long keepMb) {
        List<StackerCraneBlockEntity> serving = new ArrayList<>();
        for (StackerCraneBlockEntity dock : controller.cranes()) {
            if (dock.currentJob().filter(job -> job.requestId().filter(old::equals).isPresent()).isPresent())
                serving.add(dock);
        }
        serving.sort(Comparator.comparing((StackerCraneBlockEntity dock) -> !dock.currentJob().orElseThrow().picked())
                .thenComparingInt(StackerCraneBlockEntity::craneNumber));
        long left = Math.max(0L, keepMb);
        for (StackerCraneBlockEntity dock : serving) {
            TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
            int brings = job.picked() ? job.heldAmount() : job.plannedAmount();
            if (brings > left) {
                dock.cancelJob(job.id());
                continue;
            }
            Optional<TransportJob<ItemKey, RackPosition>> rebound = dock.rebindJobRequest(old, now);
            if (rebound.isEmpty())
                continue;
            left -= brings;
            track(rebound.get());
        }
    }

    /**
     * Whether the {@code amount} items {@code job} carries to the fluid bay at {@code bay} could be put somewhere that
     * keeps them as items instead ({@code JobPlanner#planRerouteKeepingItem}, ADR-089 amendment): the question
     * {@link #planReroute} answers next, with the job's own reservation left out in the same way.
     */
    boolean hasPlaceKeepingItem(Level level, WarehouseLayout layout, StackerCraneBlockEntity dock,
            TransportJob<ItemKey, RackPosition> job, RackPosition bay, int amount) {
        if (amount < 1 || !isOnTheWarehouse(layout, dock.craneState().pose()))
            return false;
        ledger.releaseJob(job.id());
        try {
            boolean found = planner.planRerouteKeepingItem(rerouteInput(level, layout, dock, job, false),
                    job.key(), amount, job.type(), bay).isPresent();
            if (found)
                refusedAtBay.put(job.id(), bay);
            return found;
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(level.getGameTime()))
                LOGGER.error("Warehouse controller at {} could not plan a reroute", controller.getBlockPos(), e);
            return false;
        } finally {
            track(job);
        }
    }

    /**
     * Where the {@code millibuckets} a pour trip still holds go back to ({@code JobPlanner#planPourReroute}, issue #70):
     * the nearest loaded bay of this warehouse that holds the fluid or is empty and accepts it, with room for all of it;
     * empty holds the fluid in the crane's tank.
     */
    private Optional<RerouteTarget<RackPosition>> planPourReroute(Level level, WarehouseLayout layout,
            StackerCraneBlockEntity dock, TransportJob<ItemKey, RackPosition> job,
            @Nullable RackPosition failedTarget, int millibuckets) {
        reroutedPour = job.id();
        try {
            return planner.planPourReroute(input(level, layout, dock, List.of()).build(), job, failedTarget,
                    millibuckets);
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(level.getGameTime()))
                LOGGER.error("Warehouse controller at {} could not plan a reroute", controller.getBlockPos(), e);
            return Optional.empty();
        } finally {
            reroutedPour = null;
        }
    }

    /**
     * The planner input of a reroute of {@code job}. While its key is awaited as an item ({@code afterRefusal} counts
     * as awaited), {@code keptAsItem} also names every input that may not let the item go again: one that holds it
     * ({@code PlannerInput#storeHeld}), and every Recipe Selector return input but the one it came from, where a later
     * store could credit that station's order with it. Such an input comes after the fluid bays (ADR-089 amendment).
     */
    private PlannerInput<ItemKey, RackPosition> rerouteInput(Level level, WarehouseLayout layout,
            StackerCraneBlockEntity dock, TransportJob<ItemKey, RackPosition> job, boolean afterRefusal) {
        Map<ItemKey, Boolean> awaited = new HashMap<>();
        if (afterRefusal)
            awaited.put(job.key(), true);
        return input(level, layout, dock, List.of())
                .keptAsItem((rack, key) -> (controller.takesFluidContainers(rack)
                        || controller.storeHeld(rack, key)
                        || !rack.equals(job.source()) && controller.isSelectorReturnInput(rack))
                        && awaited.computeIfAbsent(key, controller::awaitsAsItem))
                .build();
    }

    /**
     * A new target for the {@code amount} items {@code job} holds. The job's own reservation (capacity or transit at
     * its current target) is left out while planning: it stands for these very items, and would otherwise keep a former
     * target that has room for exactly them from ever qualifying again. It is tracked again afterwards (a found target
     * is tracked by the reroute report).
     *
     * @param failedTarget the target to exclude, or {@code null} for a hold retry
     */
    Optional<RerouteTarget<RackPosition>> planReroute(Level level, WarehouseLayout layout, StackerCraneBlockEntity dock,
            TransportJob<ItemKey, RackPosition> job, @Nullable RackPosition failedTarget, int amount) {
        // The reroute right after a refused drop answers as the drop check did: the key still counts as awaited, even
        // if the wait ended while the arm retracted. Otherwise a port or an output could take the container although
        // the refused bay takes it (ADR-089 amendment).
        RackPosition refused = refusedAtBay.remove(job.id());
        boolean afterRefusal = refused != null && refused.equals(failedTarget);
        if (amount < 1)
            return Optional.empty();
        // A machine on rails this warehouse does not contain can drive to nothing, so a reroute would only name a
        // target it cannot reach and the whole cycle would start again on its next location check. Answering "none"
        // puts it in HOLDING with its items, where the crane's own recovery picks it up (M21 review fix, ADR-033).
        if (!isOnTheWarehouse(layout, dock.craneState().pose()))
            return Optional.empty();
        // A pour's fluid goes back into a bay or the crane holds it (issue #70, ADR-093): never the item ladder. The
        // same for every tank trip of issue #77.
        if (job.type().carriesFluid())
            return planPourReroute(level, layout, dock, job, failedTarget, amount);
        ledger.releaseJob(job.id());
        try {
            // No collect sources: a reroute looks for a new home for items the crane already holds and never plans a
            // collect job, so gating the ports here would spend the world lookups of that pass on nothing (M18 review).
            Optional<RerouteTarget<RackPosition>> target = planner.planReroute(
                    rerouteInput(level, layout, dock, job, afterRefusal), job.key(), amount, job.type(), failedTarget);
            // The last resort of a store reroute may be an accepting port, and that spends its pulse token too, so a
            // single edge can never export one trip's leftovers and then a whole trip of its own (M17). The kind comes
            // from the target that was found, never from the job, which still names the target that failed.
            target.ifPresent(found -> spendPortToken(job, found.location(), found.kind()));
            return target;
        } catch (RuntimeException e) {
            if (planningFailures.tryLog(level.getGameTime()))
                LOGGER.error("Warehouse controller at {} could not plan a reroute", controller.getBlockPos(), e);
            return Optional.empty();
        } finally {
            track(job);
        }
    }
}
