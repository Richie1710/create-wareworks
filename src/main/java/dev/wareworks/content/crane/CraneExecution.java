package dev.wareworks.content.crane;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.CraneTraffic;
import dev.wareworks.content.controller.StorageMember;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseLayout;
import dev.wareworks.content.crane.head.HandlingHead;
import dev.wareworks.content.crane.head.TransferContext;
import dev.wareworks.content.crane.head.TransferContexts;
import dev.wareworks.content.fluid.CraneFluidPort;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.TankJobs;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseOutputBlockEntity;
import dev.wareworks.core.address.BranchGeometry;
import dev.wareworks.core.address.NetworkGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crane.CraneActivity;
import dev.wareworks.core.crane.CraneEffect;
import dev.wareworks.core.crane.CraneEvent;
import dev.wareworks.core.crane.CraneNetwork;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.crane.CraneState;
import dev.wareworks.core.crane.CraneStateMachine;
import dev.wareworks.core.crane.CraneStuckClock;
import dev.wareworks.core.crane.CraneThroughput;
import dev.wareworks.core.crane.CraneTickMotion;
import dev.wareworks.core.crane.CraneTimings;
import dev.wareworks.core.crane.HomeReturn;
import dev.wareworks.core.crane.TankFillAnimation;
import dev.wareworks.core.crane.ThroughputWindow;
import dev.wareworks.core.job.CraneKinematics;
import dev.wareworks.core.job.CraneSpeeds;
import dev.wareworks.core.job.IntakeTrip;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.RerouteTarget;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.traffic.TrafficVerdict;
import dev.wareworks.core.traffic.TrafficWait;
import dev.wareworks.core.warehouse.CraneRoute;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.core.warehouse.RouteTable;
import dev.wareworks.util.LogThrottle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Server-side execution of a stacker crane ({@code docs/stacker-crane.md} §4-6, {@code docs/warehouse-system.md} §8):
 * feeds {@link CraneStateMachine} with ticks and world observations, performs its effects on the world and reports to
 * the controller. Owned by one {@link StackerCraneBlockEntity}; server thread only.
 * <p>
 * <b>Per tick</b>: a crane with a job but without linked controller lets the controller behind the dock link it (at once
 * after loading, then every {@value #LOCATION_CHECK_INTERVAL_TICKS} ticks), so its reports are never dropped because it
 * ticked before that controller; resume a loaded state once; keep a resting crane on rails the warehouse really has
 * ({@link #keepRestingCraneOnTheRails}: inside a shrunken aisle, and back on the aisle at the dock when its own aisle
 * left the warehouse altogether); every
 * {@value #LOCATION_CHECK_INTERVAL_TICKS} ticks (and right after entering a travel phase or a geometry change) check that
 * the job's locations still exist (at most two lookups); derive the pause reason (no rotation, overstressed, a needed
 * chunk not loaded); apply the tick event and every event its effects produce in the same tick; book the tick into the
 * rolling throughput window ({@link #recordThroughput}, one record and a counter); publish changes.
 * <p>
 * <b>Effects.</b> {@code PerformPick} / {@code PerformDrop} resolve the location ({@link TransferContexts#resolve}): not
 * loaded → no answer (the machine repeats it every unpaused tick), missing → {@code SourceMissing} /
 * {@code TargetMissing}, available → the real transfer through the handling head, whose real result is the answer. A full
 * output station answers {@code OutputFull} without touching the inventory. A target that takes containers by
 * <b>exchange</b> only — a fluid bay — answers {@code Exchanged} instead of a drop result, with the item to expect back
 * taken from a simulated exchange in the same tick ({@link #performExchange}); a fill trip's empty containers are
 * <b>filled</b> there instead and the answer names the station the trip goes on to ({@link #performFill}, M31).
 * {@code RequestReroute} asks the linked
 * controller ({@code planReroute}); without controller the answer is "none" (hold). Reports go to the linked controller
 * if there is one; the controller re-derives its reservations from the crane's job anyway.
 * <p>
 * <b>Requests.</b> A rerouted job no longer serves its request (the request's output is its destination), and a delivery
 * the controller no longer counts for an open request detaches it as well, so the controller never counts a request
 * twice.
 * <p>
 * <b>Traffic (issue #14, ADR-075).</b> A crane of a warehouse with several cranes asks its controller's traffic ledger
 * before every motion tick ({@link #trafficTick}): a <b>normal</b> tick while it stays on its blocks or drives a route
 * its claim covers, a <b>detour</b> tick along the route it is committed to when its phase wants somewhere it has not
 * been granted yet, and otherwise a <b>hold</b> tick with stopped speeds, in which nothing changes at all. Without a
 * loaded controller it may still work on the blocks it stands on, and holds everything else. A crane of a warehouse
 * with one crane never asks and never holds.
 * <p>
 * <b>Head and job stay in step.</b> The job's held amount always equals the head's count of the job key. After loading
 * (or if a foreign inventory broke the contract), {@link #reconcileHeadWithJob} makes the job follow the real head, and
 * items of other keys are dropped at the dock, never deleted.
 */
final class CraneExecution {
    /** Interval of the job location checks while travelling or waiting. */
    static final int LOCATION_CHECK_INTERVAL_TICKS = 20;
    /** Interval of drift-correcting syncs while the crane moves ({@code docs/stacker-crane.md} §5). */
    static final int MOVING_SYNC_INTERVAL_TICKS = 20;
    /** Upper bound for state machine events processed in one call (a normal tick needs a handful). */
    static final int MAX_EVENTS_PER_CALL = 64;
    private static final long CHECK_NOW = Long.MIN_VALUE;

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Lost-aisle recoveries of any dock since the server started (issue #76, read by the GameTests' watches). */
    private static final java.util.concurrent.atomic.AtomicInteger LOST_AISLE_RECOVERIES =
            new java.util.concurrent.atomic.AtomicInteger();
    /**
     * One warning per server run is enough for a configuration that stops every crane. Reset by
     * {@link #onServerStarting()}: this is a class static, and a single-player client's JVM outlives every integrated
     * server it starts, so without the reset a player who fixes the config and rejoins would never see the line again.
     */
    private static boolean zeroSpeedFactorLogged;

    private final StackerCraneBlockEntity crane;
    private final CraneSounds sounds = new CraneSounds();
    @Nullable
    private CraneStateMachine<ItemKey, RackPosition> machine;
    private CranePauseReason pauseReason = CranePauseReason.NONE;
    private boolean resumePending;
    private boolean syncRequested;
    /**
     * What the pour under way really moves, worked out on the server when the {@code DROP} phase of a pour trip starts
     * ({@link #pourPreviewMb()}); {@link #NO_POUR_PREVIEW} in every other phase. Never saved: a reload in the phase
     * works it out again on the first tick.
     */
    private int pourPreviewMb = NO_POUR_PREVIEW;
    /** The warehouse traffic that gated this tick's motion, if any; told the pose the tick ended at (issue #14). */
    @Nullable
    private CraneTraffic trafficOfThisTick;
    /** Whether this crane already asked for a relink because the controller lists its dock under another number. */
    private boolean relinkAsked;
    /**
     * Ticks this crane has had nothing to do ({@link HomeReturn#countIdle}). Derived, never saved and never synced: a
     * crane that has just loaded starts waiting from zero, which is the harmless direction — it waits a little longer
     * before it goes home and never drives off in the tick a world opens.
     */
    private int idleTicks;
    /**
     * Quarter turns the machine really swung in the tick being applied, summed over every transition of it
     * ({@link CraneStateMachine.Transition#quarterTurnsSwung()}, M25 review fix).
     * <p>
     * It comes from the state machine and not from the two end poses, because a tick's travel budget can cross several
     * legs of a route while {@code CranePose#yawDelta} answers along the shortest arc: two corners taken in opposite
     * directions net zero, three in one direction read as one. Reset at the top of every tick, read once by
     * {@link #recordThroughput}. Derived, never saved and never synced.
     */
    private double tickQuarterTurnsSwung;
    /**
     * What the machine got done in the rolling minute behind it (M25, issue #16, ADR-039). Derived, never saved and
     * never synced from here: the dock asks for a snapshot only while a player really looks at it through goggles.
     * <p>
     * Game time is contiguous across a restart, so saving the buckets would be arithmetically defensible and would
     * still claim a minute of work for a machine that stood still. Nothing in {@link CranePersistence} is touched.
     */
    private final ThroughputWindow window = new ThroughputWindow();
    /**
     * Whether a loaded state is being made consistent right now ({@link #resume}), so the reports that come out of
     * {@code CraneStateMachine#resume}'s sanitising are not counted as work.
     * <p>
     * This matters for exactly one case and it would be wrong by exactly one trip: a job that was already delivered
     * before the save resumes through {@code enter(COMPLETE)}, which emits {@code ReportComplete} — and a window that
     * has not run a single tick would then open with "1 trip" on a machine that has not moved since the world loaded.
     */
    private boolean resuming;
    /**
     * Counts the ticks in which the crane could not proceed (crane lights, {@link CraneStuckClock}). Derived, never
     * saved: a crane that has just loaded starts counting from zero. Clients learn the flag only when it changes.
     */
    private final CraneStuckClock stuckClock = new CraneStuckClock();
    /** Whether a drop or an exchange was reported in the tick being applied; reset at the top of every tick. */
    private boolean deliveredThisTick;
    private long nextLocationCheckTick = CHECK_NOW;
    private long nextMovingSyncTick = CHECK_NOW;
    private long nextControllerLookupTick = CHECK_NOW;
    /** Rate limit for contract violations: a second, different foreign inventory must still be reportable. */
    private final LogThrottle contractViolations = new LogThrottle();
    /** Rate limit for "the aisle under the crane left the warehouse", which a player fixes by putting one rail back. */
    private final LogThrottle lostAisles = new LogThrottle();

    /** What the traffic ledger lets a crane do in one tick (issue #14, ADR-075 §4.1). */
    private enum TrafficStep {
        /** An ordinary tick. */
        NORMAL,
        /** One motion tick along the committed route, everything else unchanged ({@link CraneEvent.Detour}). */
        DETOUR,
        /** No motion at all: the tick is applied with stopped speeds. */
        HOLD
    }

    /** The step of this tick, and for a detour the route and where it ends. */
    private record TrafficTick(TrafficStep step, @Nullable CraneRoute route, @Nullable CranePose target) {
        static final TrafficTick NORMAL = new TrafficTick(TrafficStep.NORMAL, null, null);
        static final TrafficTick HOLD = new TrafficTick(TrafficStep.HOLD, null, null);
    }

    CraneExecution(StackerCraneBlockEntity crane) {
        this.crane = Objects.requireNonNull(crane, "crane");
    }

    CranePauseReason pauseReason() {
        return pauseReason;
    }

    /** Whether the crane has not been able to proceed for {@link CraneStuckClock#STUCK_TICKS} ticks. */
    boolean isStuck() {
        return stuckClock.stuck();
    }

    /** The crane's sounds (motion, arm, transfers; {@code docs/stacker-crane.md} §8). */
    CraneSounds sounds() {
        return sounds;
    }

    /**
     * What the machine got done in the rolling minute behind it ({@code docs/stacker-crane.md} §9). O(1) and one small
     * record, so a watching player may ask once a second without a budget worry.
     */
    CraneThroughput throughput() {
        return window.snapshot();
    }

    /** A saved state was read: make it consistent and resume it on the next tick. */
    void onLoaded() {
        resumePending = true;
        syncRequested = true;
        stuckClock.reset();
        nextLocationCheckTick = CHECK_NOW;
        nextControllerLookupTick = CHECK_NOW;
    }

    void onGeometryChanged() {
        nextLocationCheckTick = CHECK_NOW;
        syncRequested = true;
    }

    void requestSync() {
        syncRequested = true;
    }

    /**
     * {@link #pourPreviewMb()} outside the {@code DROP} phase of a pour trip: the client's "no preview yet"
     * ({@link TankFillAnimation#UNKNOWN_ROOM}), which is what clients get for it.
     */
    static final int NO_POUR_PREVIEW = TankFillAnimation.UNKNOWN_ROOM;

    /**
     * The millibuckets the pour of the current {@code DROP} phase moves into its target, as the server's simulation
     * said when the phase started (issue #70): synced to clients, so the tank's fill animation lowers the level by what
     * the station really takes and not by what a client's possibly stale copy of the station's tank suggests (a pump
     * draining a compartment never syncs the station). {@link #NO_POUR_PREVIEW} while no pour runs or its target could
     * not be asked.
     */
    int pourPreviewMb() {
        return pourPreviewMb;
    }

    /** Whether the state machine would accept a job (the block entity adds power and head checks). */
    boolean canAcceptJob() {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        return !resumePending && state.canAcceptJob() && !state.paused() && pauseReason == CranePauseReason.NONE;
    }

    boolean assign(Level level, TransportJob<ItemKey, RackPosition> job) {
        apply(level, CraneEvent.jobAssigned(job));
        boolean accepted = crane.currentJob().map(current -> current.id().equals(job.id())).orElse(false);
        if (accepted) {
            nextLocationCheckTick = CHECK_NOW;
            syncRequested = true;
            publishIfRequested(level);
        }
        return accepted;
    }

    boolean cancel(Level level, UUID jobId) {
        if (resumePending) {
            // A controller may cancel before this crane's first tick after loading: make the loaded state consistent.
            resumePending = false;
            resume(level);
        }
        if (crane.currentJob().map(job -> job.id().equals(jobId)).orElse(false)) {
            apply(level, CraneEvent.jobCancelled());
            syncRequested = true;
            publishIfRequested(level);
            return true;
        }
        return false;
    }

    /** How many cranes were put back on the aisle at their dock because theirs was gone (issue #76). */
    public static int lostAisleRecoveries() {
        return LOST_AISLE_RECOVERIES.get();
    }

    // --- tick ----------------------------------------------------------------------------------------------------

    void tick(Level level) {
        long now = level.getGameTime();
        tickQuarterTurnsSwung = 0.0;
        deliveredThisTick = false;
        linkControllerIfNeeded(now);
        if (resumePending) {
            resumePending = false;
            resume(level);
        }
        checkPourHasATank(level);
        CraneState<ItemKey, RackPosition> before = crane.craneState();
        keepRestingCraneOnTheRails(level);
        if (crane.craneState().job().isPresent() && now >= nextLocationCheckTick) {
            nextLocationCheckTick = now + LOCATION_CHECK_INTERVAL_TICKS;
            checkJobLocations(level);
        }

        // Read the speed factors once: the pause reason needs them again, and this runs for every dock every tick.
        CraneKinematics.Params kinematics = StackerCraneBlockEntity.kinematicParams();
        CraneSpeeds speeds = StackerCraneBlockEntity.speedsFor(kinematics, crane.getSpeed());
        CranePauseReason reason = pauseReasonFor(level, speeds, kinematics);
        if (reason != pauseReason) {
            pauseReason = reason;
            syncRequested = true;
        }
        boolean paused = reason != CranePauseReason.NONE;
        if (paused != crane.craneState().paused())
            apply(level, paused ? CraneEvent.paused() : CraneEvent.resumed());
        returnHomeIfIdle();
        // A crane of a warehouse with one crane never asks: the step is a normal tick, exactly as up to 0.17.1.
        TrafficTick traffic = crane.inTraffic() ? trafficTick(now) : TrafficTick.NORMAL;
        CraneSpeeds applied = traffic.step() == TrafficStep.HOLD ? CraneSpeeds.STOPPED : speeds;
        switch (traffic.step()) {
            case NORMAL, HOLD -> apply(level, CraneEvent.tick(applied));
            case DETOUR -> apply(level, CraneEvent.detour(speeds, traffic.target(), traffic.route()));
        }

        CraneState<ItemKey, RackPosition> after = crane.craneState();
        // Where the machine really stopped this tick, for the controller's save and for a ledger built while this
        // chunk is away: the pose before the step would leave the block it moved onto unclaimed (issue #14).
        CraneTraffic gatedBy = trafficOfThisTick;
        trafficOfThisTick = null;
        if (gatedBy != null)
            gatedBy.noteStanding(crane.getBlockPos(), after.pose());
        sounds.afterTick(level, crane, before.pose(), after, applied);
        recordThroughput(now, before, after);
        if (after.phase() != before.phase() || !after.target().equals(before.target())
                || !after.job().equals(before.job()))
            syncRequested = true;
        updatePourPreview(level, after);
        if (after.isMoving() && now >= nextMovingSyncTick)
            syncRequested = true;
        // Crane lights: whether the crane could proceed this tick. Clients are told only when the flag flips.
        if (stuckClock.tick(new CraneStuckClock.Input(paused, after.job().isPresent(), after.phase(),
                !before.pose().equals(after.pose()), traffic.step() == TrafficStep.HOLD, deliveredThisTick)))
            syncRequested = true;
        crane.dropKeptSenseUnlessResting();
        publishIfRequested(level);
    }

    /**
     * Books this tick into the rolling window: one classification and one counter increment (M25, issue #16).
     * <p>
     * <b>What it costs, because this is the only per-tick path the feature has:</b> one {@link CraneTickMotion} record
     * (four fields), an exhaustive {@code switch} over the phase, and two array writes plus four adds inside
     * {@link ThroughputWindow#record}. No allocation beyond that record, no collection, no map lookup, no world
     * access, no scan, and nothing is published — the dock syncs these numbers only while a player really looks at it.
     * <p>
     * The poses are the same two {@link CraneSounds#afterTick} compares, read at the same two points of the tick with
     * the same epsilon, and the state is {@code after}, so the pause this tick decided is the pause that is booked.
     * <p>
     * The <b>swing</b> is the one thing the two poses cannot say: it comes from {@link #tickQuarterTurnsSwung}, which
     * the state machine filled from the route it stepped the tick with. On the default configuration the two readings
     * are identical — one quarter turn already spends a whole tick's travel budget — and they part company exactly
     * where the pose pair goes wrong, on a tick that crossed more than one corner (M25 review fix).
     */
    private void recordThroughput(long now, CraneState<ItemKey, RackPosition> before,
            CraneState<ItemKey, RackPosition> after) {
        CraneTickMotion motion = CraneTickMotion.of(before.pose(), after.pose(), tickQuarterTurnsSwung);
        window.record(now, CraneActivity.of(after, motion), motion.quarterTurns());
    }

    /**
     * A crane that has had nothing to do for {@code crane.returnHomeIdleTicks} drives back to its home point — or, on a
     * warehouse without one, to its dock ({@link HomeReturn}, M21, ADR-034, {@code docs/stacker-crane.md} §4.7).
     * <p>
     * <b>The whole return is one line of state: the resting target of {@link CranePhase#IDLE}.</b> Nothing else is
     * added — no phase, no event, no job, no timer in the state machine — and that is what buys every property the
     * feature has to have:
     * <ul>
     * <li><b>Interruptible at any tick, mid-turn included.</b> A crane driving home is idle, so it accepts a job in the
     * tick that job is planned; entering {@code TRAVEL_TO_SOURCE} simply computes another target from the pose the
     * machine really has, wherever in a quarter turn that is. The return can therefore never delay work by a single
     * tick.</li>
     * <li><b>It holds no chunk.</b> A return is not a {@code TransportJob}, so {@code ChunkKeepDecision} still sees a
     * warehouse with nothing to do and keeps letting its chunks go ({@code chunkKeepWork}).</li>
     * <li><b>A warehouse of one straight aisle never moves at all</b> ({@link HomeReturn#enabled()}), which is what
     * every warehouse did before M21 and what a single-aisle GameTest pins.</li>
     * </ul>
     * A home point the machine cannot drive to is <b>reported, not obeyed</b>: the target goes back to where the crane
     * stands, so it waits there rather than pushing against rails that are not connected, and the home point's own red
     * lamp and goggle line say why. The pose is clamped to the rails the dock knows exactly as
     * {@link #keepRestingCraneOnTheRails} would clamp it, so the two never fight over the same target.
     */
    private void returnHomeIfIdle() {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        boolean waiting = pauseReason == CranePauseReason.NONE
                && HomeReturn.isWaiting(state.phase(), state.job().isPresent(), state.paused());
        idleTicks = HomeReturn.countIdle(idleTicks, waiting);
        if (!waiting)
            return;
        if (crane.isLeavingWarehouse() || crane.isReturningHome()) {
            // The warehouse has no room for this crane any more (issue #14, ADR-075 §2.5), or its controller was broken
            // while it was out off its own aisle (issue #76, ADR-100): it goes straight to its own dock, whatever the
            // idle delay says, and is let go once it is parked there. A returning crane has no controller, so it is
            // given no new job on the way.
            CranePose dock = crane.homePose();
            if (!state.target().equals(dock)) {
                crane.setCraneState(state.withTarget(dock));
                syncRequested = true;
            }
            return;
        }
        // The two cheapest questions first, because they are the ones that answer "nothing to do" for every warehouse
        // that does not return its crane: a config read and a counter, with nothing built and nothing allocated. A
        // warehouse of one straight aisle — every world built before M21 — leaves here on every tick.
        // A warehouse of several cranes returns them even on one straight aisle (issue #14): a crane left where its
        // last job ended may stand in another one's way.
        if (WareworksConfig.returnHomeIdleTicks() <= HomeReturn.OFF || (crane.aisleCount() <= 1 && !crane.inTraffic()))
            return;
        HomeReturn rule = crane.homeReturn();
        if (!rule.returnsAfter(idleTicks))
            return;
        WarehouseLayout warehouse = crane.warehouse();
        NetworkGeometry network = warehouse.network();
        CranePose home;
        if (rule.home().isEmpty() && crane.isMember()) {
            // A member without a home point parks on its own dock, which is no position 0 of the first aisle.
            home = crane.homePose();
        } else {
            int homeBranch = rule.homeBranch();
            if (homeBranch >= network.branchCount())
                return; // the aisle it names is gone: the next geometry refresh gives this dock another home point
            home = rule.parkPose(network.branch(homeBranch).heading()).orElseThrow();
            BranchGeometry branch = network.branch(homeBranch);
            home = home.withXY(Mth.clamp(home.x(), 0.0, branch.length()),
                    Mth.clamp(home.y(), 0.0, network.height() - 1.0));
            // A crane that keeps its sense on its own dock does not turn in place there (issue #76, ADR-100).
            if (crane.isRestingSenseKept())
                home = home.keepingSenseOf(state.pose());
        }
        // A machine already named on the aisle it has to reach always can, so the route question — which derives the
        // network's corner blocks — is asked only for a trip that really crosses one ({@code RouteTable#canDrive} says
        // the same, but it would build the table first, on every tick of a crane that is simply parked).
        int from = state.pose().branch();
        boolean canDrive = from == home.branch()
                || warehouse.routes().canDrive(from, state.pose().x(), home.branch(), home.x());
        CranePose wanted = canDrive ? home : state.pose().withArm(CranePose.RETRACTED);
        if (state.target().equals(wanted))
            return; // already there, or already on the way
        crane.setCraneState(state.withTarget(wanted));
        syncRequested = true;
    }

    /**
     * Asks the traffic ledger what this crane may do in this tick (issue #14, ADR-075 §4.1), for a crane of a warehouse
     * with several cranes only. The pass of this game tick runs first if nobody has run it yet, so whatever block
     * entity ticks first, every crane of the warehouse is judged as it stood at the end of the last tick.
     * <ul>
     * <li>Without a loaded controller nobody can grant anything: the crane works on the blocks it stands on and holds
     * everything else, keeping its claim.</li>
     * <li>An idle crane ordered aside rests where it is sent — its resting target follows the order — and every crane
     * that moves aside waits a whole {@code crane.returnHomeIdleTicks} there before it drives home again.</li>
     * <li>The ledger's claim and whether the crane is held or detouring are kept on the dock, for its save and for
     * clients, which must not animate a held crane on.</li>
     * </ul>
     */
    private TrafficTick trafficTick(long now) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        CranePose pose = state.pose();
        CranePose target = state.target();
        Optional<WarehouseControllerBlockEntity> controller = crane.linkedControllerEntity();
        Optional<CraneTraffic> traffic = controller.flatMap(WarehouseControllerBlockEntity::traffic);
        // How many levels the warehouse has, for the mast note of a crane whose own mast is lower (issue #14).
        int levels = controller.flatMap(WarehouseControllerBlockEntity::warehouse)
                .map(warehouse -> warehouse.network().height()).orElse(0);
        if (traffic.isPresent()) {
            traffic.get().ensurePass(now);
            // The number the controller lists this dock under, not the one this crane saved: a crane before it may
            // have left while this chunk was away, and the ledger's slot of the saved number is then another crane's.
            if (traffic.get().numberOf(crane.getBlockPos()).orElse(0) != crane.craneNumber()) {
                if (!relinkAsked)
                    controller.get().requestRelink(); // once: the relink names it again, or lets it go
                relinkAsked = true;
                traffic = Optional.empty();
            } else {
                relinkAsked = false;
            }
        }
        if (traffic.isEmpty()) {
            boolean stays = pose.arm() > CranePose.RETRACTED || staysOnItsBlocks(pose, target);
            if (crane.setTrafficState(crane.trafficClaim(), !stays, null))
                syncRequested = true;
            if (crane.setTrafficInfo(trafficInfo(null, !stays, levels)))
                syncRequested = true;
            return stays ? TrafficTick.NORMAL : TrafficTick.HOLD;
        }
        CraneTraffic ledger = traffic.get();
        trafficOfThisTick = ledger;
        int number = crane.craneNumber();
        if (ledger.verdict(number) instanceof TrafficVerdict.Yield yield) {
            idleTicks = 0;
            if (state.phase() == CranePhase.IDLE && state.job().isEmpty()) {
                CranePose park = StackerCraneBlockEntity.detourTarget(pose, yield.route());
                if (!target.equals(park)) {
                    crane.setCraneState(state.withTarget(park));
                    target = park;
                    syncRequested = true;
                }
            }
        }
        CraneRoute motionRoute = pose.branch() == target.branch() ? null
                : crane.craneNetwork().route(pose.branch(), pose.x(), target.branch(), target.x()).orElse(null);
        TrafficTick tick = switch (ledger.gate(number, pose, target, motionRoute)) {
            case NORMAL -> TrafficTick.NORMAL;
            case HOLD -> TrafficTick.HOLD;
            case DETOUR -> ledger.detourRoute(number, pose)
                    .map(route -> new TrafficTick(TrafficStep.DETOUR, route,
                            StackerCraneBlockEntity.detourTarget(pose, route)))
                    .orElse(TrafficTick.HOLD);
        };
        if (crane.setTrafficState(ledger.claim(number), tick.step() == TrafficStep.HOLD, tick.route()))
            syncRequested = true;
        if (crane.setTrafficInfo(trafficInfo(ledger, tick.step() == TrafficStep.HOLD, levels)))
            syncRequested = true;
        return tick;
    }

    /**
     * What this crane's goggles say about the other cranes this tick (issue #14, ADR-075 §15.1): its number, the
     * reason it stands still and the crane and rail that reason names, the rails it has reserved, and how many levels
     * its mast serves when that is fewer than the warehouse has. Built from what the tick already decided — the
     * ledger's verdict, the claim the crane keeps, whether it is held — so it costs a record and no lookup.
     *
     * @param ledger the warehouse's traffic, or {@code null} while the controller is not loaded
     * @param held   whether the crane stands still for traffic this tick
     * @param levels the levels the warehouse has, 0 when unknown
     */
    private CraneTrafficInfo trafficInfo(@Nullable CraneTraffic ledger, boolean held, int levels) {
        int number = crane.craneNumber();
        int mast = crane.mastHeight();
        CraneTrafficInfo info = CraneTrafficInfo.quiet(number, crane.craneCount(),
                levels > 0 && mast < levels ? mast : 0);
        CraneTrafficClaim claim = crane.trafficClaim();
        if (claim.committed()) {
            CraneRoute route = claim.route().get();
            info = info.withReservation(route.fromBranch(), (int) Math.round(route.fromX()), claim.stopBranch(),
                    claim.stopX());
        }
        if (ledger == null)
            return held ? info.withLine(CraneTrafficInfo.Line.NO_CONTROLLER, 0, CraneTrafficInfo.NO_POSITION,
                    CraneTrafficInfo.NO_POSITION) : info;
        if (ledger.stranded(number))
            return info.withLine(CraneTrafficInfo.Line.STRANDED, 0, CraneTrafficInfo.NO_POSITION,
                    CraneTrafficInfo.NO_POSITION);
        TrafficVerdict verdict = ledger.verdict(number);
        if (verdict instanceof TrafficVerdict.Yield yield)
            return info.withLine(CraneTrafficInfo.Line.MOVING_ASIDE, yield.forCrane(), CraneTrafficInfo.NO_POSITION,
                    CraneTrafficInfo.NO_POSITION);
        if (!held || !(verdict instanceof TrafficVerdict.Hold hold))
            return info;
        TrafficWait waiting = hold.waiting();
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        // An idle crane that cannot get to where it parks waits for nothing a job needs: it says so in its own words.
        boolean resting = state.phase() == CranePhase.IDLE && state.job().isEmpty();
        CraneTrafficInfo.Line line = switch (waiting.reason()) {
            case PATH_HELD, CRANE_STOPPED, CRANE_UNLOADED -> resting ? CraneTrafficInfo.Line.PARK_BLOCKED
                    : switch (waiting.reason()) {
                        case CRANE_STOPPED -> CraneTrafficInfo.Line.CRANE_STOPPED;
                        case CRANE_UNLOADED -> CraneTrafficInfo.Line.CRANE_UNLOADED;
                        default -> CraneTrafficInfo.Line.PATH_HELD;
                    };
            case GIVING_WAY -> CraneTrafficInfo.Line.GIVING_WAY;
            case WOULD_CUT_OFF -> CraneTrafficInfo.Line.WOULD_CUT_OFF;
            case NO_PATH -> CraneTrafficInfo.Line.NO_PATH;
            case NO_CONTROLLER -> CraneTrafficInfo.Line.NO_CONTROLLER;
        };
        int[] rail = line == CraneTrafficInfo.Line.PATH_HELD ? ledger.railOf(waiting.cell()).orElse(null) : null;
        return info.withLine(line, waiting.otherCrane(), rail == null ? CraneTrafficInfo.NO_POSITION : rail[0],
                rail == null ? CraneTrafficInfo.NO_POSITION : rail[1]);
    }

    /** Whether the target lies on the one or two blocks the machine stands on, so reaching it needs no grant. */
    private static boolean staysOnItsBlocks(CranePose pose, CranePose target) {
        return pose.branch() == target.branch() && target.x() >= Math.floor(pose.x())
                && target.x() <= Math.ceil(pose.x());
    }

    /**
     * A crane with a job and no linked controller asks the controller directly behind the dock to link it now. Without
     * this, a dock that ticks before its controller after loading (ticker order is arbitrary), or whose controller sits
     * in a chunk that is loaded but does not tick, would deliver without reporting: the request would keep its amount
     * and be served twice. One block entity lookup, at once after loading and then at most every
     * {@value #LOCATION_CHECK_INTERVAL_TICKS} ticks.
     */
    private void linkControllerIfNeeded(long now) {
        if (now < nextControllerLookupTick || crane.craneState().job().isEmpty())
            return;
        nextControllerLookupTick = now + LOCATION_CHECK_INTERVAL_TICKS;
        if (crane.linkedControllerEntity().isEmpty())
            crane.linkControllerBehind();
    }

    private void publishIfRequested(Level level) {
        if (!syncRequested)
            return;
        syncRequested = false;
        nextMovingSyncTick = level.getGameTime() + MOVING_SYNC_INTERVAL_TICKS;
        crane.publishState();
    }

    /**
     * The state machine, rebuilt whenever the timings <b>or the rails</b> change: it plans its motion on the network
     * the dock knows right now, so a crane follows a warehouse a player has just bent or straightened (ADR-033).
     */
    private CraneStateMachine<ItemKey, RackPosition> machine() {
        CraneTimings timings = new CraneTimings(Math.max(CraneTimings.MIN_TICKS, WareworksConfig.transferTicks()),
                Math.max(CraneTimings.MIN_TICKS, WareworksConfig.retryTicks()),
                Math.max(CraneTimings.MIN_TICKS, WareworksConfig.holdRetryTicks()));
        CraneNetwork network = crane.craneNetwork();
        CraneStateMachine<ItemKey, RackPosition> current = machine;
        if (current == null || !current.timings().equals(timings) || !current.network().equals(network)) {
            current = new CraneStateMachine<>(Function.identity(), timings, network);
            machine = current;
        }
        return current;
    }

    /**
     * Resumes a loaded state: head and job in step first, then {@link CraneStateMachine#resume}.
     * <p>
     * The whole call is marked as {@link #resuming}, so the throughput window does not count the reports that
     * sanitising a saved state produces as work this machine did (see that field).
     */
    private void resume(Level level) {
        resuming = true;
        try {
            reconcileHeadWithJob(level);
            CraneStateMachine<ItemKey, RackPosition> stateMachine = machine();
            CraneStateMachine.Transition<ItemKey, RackPosition> transition = stateMachine.resume(crane.craneState());
            crane.setCraneState(transition.state());
            Deque<CraneEvent<ItemKey, RackPosition>> events = new ArrayDeque<>();
            for (CraneEffect<ItemKey, RackPosition> effect : transition.effects())
                execute(level, effect, events);
            drain(level, stateMachine, events);
        } finally {
            resuming = false;
        }
        syncRequested = true;
    }

    /** Applies {@code event} and every event its effects produce, in order. */
    void apply(Level level, CraneEvent<ItemKey, RackPosition> event) {
        Deque<CraneEvent<ItemKey, RackPosition>> events = new ArrayDeque<>();
        events.add(event);
        drain(level, machine(), events);
    }

    private void drain(Level level, CraneStateMachine<ItemKey, RackPosition> stateMachine,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        for (int processed = 0; !events.isEmpty(); processed++) {
            if (processed >= MAX_EVENTS_PER_CALL) {
                LOGGER.error("Stacker crane at {} produced more than {} events in one tick; the rest waits for the next "
                        + "tick", crane.getBlockPos(), MAX_EVENTS_PER_CALL);
                return;
            }
            CraneEvent<ItemKey, RackPosition> event = events.poll();
            CraneStateMachine.Transition<ItemKey, RackPosition> transition;
            try {
                transition = stateMachine.apply(crane.craneState(), event);
            } catch (IllegalArgumentException | IllegalStateException e) {
                // A result contradicted the state (e.g. a foreign inventory broke its contract). The real head is the
                // truth: make the job follow it, and let the machine repair the rest on the next tick.
                if (contractViolations.tryLog(level.getGameTime()))
                    LOGGER.error("Stacker crane at {} rejected {}; re-reading its handling head", crane.getBlockPos(),
                            event, e);
                reconcileHeadWithJob(level);
                resumePending = true;
                return;
            }
            crane.setCraneState(transition.state());
            tickQuarterTurnsSwung += transition.quarterTurnsSwung();
            for (CraneEffect<ItemKey, RackPosition> effect : transition.effects())
                execute(level, effect, events);
        }
    }

    // --- effects -------------------------------------------------------------------------------------------------

    private void execute(Level level, CraneEffect<ItemKey, RackPosition> effect,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        switch (effect) {
            case CraneEffect.PerformPick<ItemKey, RackPosition> pick -> performPick(level, pick, events);
            case CraneEffect.PerformDrop<ItemKey, RackPosition> drop -> performDrop(level, drop, events);
            case CraneEffect.RequestReroute<ItemKey, RackPosition> reroute -> events.add(reroute(reroute));
            case CraneEffect.ReportPicked<ItemKey, RackPosition> picked ->
                    crane.linkedControllerEntity().ifPresent(controller -> controller.onCranePicked(crane, picked.job()));
            case CraneEffect.ReportDelivered<ItemKey, RackPosition> delivered -> reportDelivered(delivered);
            case CraneEffect.ReportExchanged<ItemKey, RackPosition> exchanged -> reportExchanged(exchanged);
            case CraneEffect.ReportRerouted<ItemKey, RackPosition> rerouted -> reportRerouted(rerouted);
            case CraneEffect.ReportComplete<ItemKey, RackPosition> complete -> {
                if (!resuming)
                    window.addTrip();
                crane.linkedControllerEntity().ifPresent(controller -> controller.onCraneJobFinished(crane,
                        complete.job()));
            }
            case CraneEffect.ReportAbort<ItemKey, RackPosition> abort ->
                    crane.linkedControllerEntity().ifPresent(controller -> controller.onCraneJobAborted(crane,
                            abort.job(), abort.reason()));
            case CraneEffect.PhaseChanged<ItemKey, RackPosition> changed -> {
                syncRequested = true;
                if (changed.to() == CranePhase.TRAVEL_TO_SOURCE || changed.to() == CranePhase.TRAVEL_TO_TARGET)
                    nextLocationCheckTick = CHECK_NOW;
                // M19 (issue #10): the job is only really gone one tick after ReportComplete, when the state machine
                // falls back to IDLE — that is the moment the aisle may have nothing left to do, so its chunk hold is
                // re-decided then rather than at the next bounded re-check. It covers an aborted and a lost job too.
                if (changed.to() == CranePhase.IDLE)
                    crane.linkedControllerEntity().ifPresent(WarehouseControllerBlockEntity::markChunkKeepDirty);
                crane.onPhaseChanged(changed.from(), changed.to());
            }
        }
    }

    private void performPick(Level level, CraneEffect.PerformPick<ItemKey, RackPosition> pick,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        TransportJob<ItemKey, RackPosition> job = pick.job();
        if (job.type().carriesFluid()) {
            performPump(level, pick, events);
            return;
        }
        TransferContexts.Resolution source = TransferContexts.resolve(level, crane.warehouse(), pick.source(),
                job.sourceKind());
        switch (source.status()) {
            case UNLOADED -> {
                // No answer: the machine repeats the pick in the next unpaused tick.
            }
            case MISSING -> events.add(CraneEvent.sourceMissing());
            case AVAILABLE -> {
                int picked = crane.head().pick(source.context().orElseThrow(), job.key(), pick.amount());
                sounds.onPicked(level, crane, picked);
                events.add(CraneEvent.pickResult(picked));
            }
        }
    }

    private void performDrop(Level level, CraneEffect.PerformDrop<ItemKey, RackPosition> drop,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        TransportJob<ItemKey, RackPosition> job = drop.job();
        if (job.type().carriesFluid()) {
            performPour(level, drop, events);
            return;
        }
        TransferContexts.Resolution resolution = TransferContexts.resolve(level, crane.warehouse(), drop.target(),
                job.targetKind());
        switch (resolution.status()) {
            case UNLOADED -> {
                // No answer: the machine repeats the drop in the next unpaused tick.
            }
            case MISSING -> events.add(CraneEvent.targetMissing());
            case AVAILABLE -> {
                HandlingHead head = crane.head();
                if (head.count(job.key()) != drop.amount()) {
                    // Never report items that are not in the head: follow the head, retry next tick.
                    reconcileHeadWithJob(level);
                    return;
                }
                TransferContext target = resolution.context().orElseThrow();
                // A fluid bay takes containers by exchange and never by insertion (M30, issue #21, D1/D3), so its drop
                // is a different operation and its refusal must not fall through to one: the bay logs an insertion as
                // the caller error it would otherwise be. Asked before the full-station gate below, which a STORAGE
                // target can never reach anyway.
                // Which way is decided by what the head holds (M31, issue #21, ADR-073): a filled container is drained,
                // as in M30; an empty one is filled, and only for a fill trip — an empty container at a bay on any other
                // job is a planner defect and is refused like a full bay, never filled.
                if (target.exchangesOnly()) {
                    // Something may have started to wait for this very container since the trip was planned (ADR-089
                    // amendment): it is not drained then, but refused like a full bay, and the reroute takes it to a
                    // place that keeps it an item. Only while there is one: otherwise it is poured, and that is also
                    // how a carry rerouted to a bay for want of such a place is accepted here.
                    if (FluidContainers.carriesFluid(job.key()) && crane.linkedControllerEntity()
                            .map(controller -> controller.keepsOffFluidBay(crane, job, drop.target(), drop.amount()))
                            .orElse(false))
                        events.add(CraneEvent.dropResult(0, drop.amount()));
                    else if (FluidContainers.carriesFluid(job.key()))
                        performExchange(level, job, target, drop.amount(), events);
                    else if (job.type() == JobType.FILL)
                        performFill(level, job, target, drop.amount(), events);
                    else
                        events.add(CraneEvent.dropResult(0, drop.amount()));
                    return;
                }
                // Every station the crane delivers to on someone's behalf is checked, not only an output: a
                // production station that filled up between planning and the drop would otherwise be handed a full
                // carry, deliver nothing and send all of it back into storage, one wasted round trip per slot the
                // player's machine frees (LocationKind#isDeliveryTarget, M11 review fix).
                // A STORE job is excluded, however delivery-like its target is (M17, issue #12): waiting is right when
                // somebody is waiting for the items, and wrong for a store into an accepting port — the crane would park
                // in front of a full overflow port and block the whole aisle. Such a job takes the storage path instead:
                // it drops, delivers 0 and has its leftovers rerouted. The test is the positive JobType#waitsAtAFullTarget
                // rather than "not a store" (M18, issue #13): a COLLECT job never has a delivery target either.
                if (job.type().waitsAtAFullTarget() && job.targetKind().isDeliveryTarget()
                        && simulateInsert(target, job.key()) < 1) {
                    // A warehouse port is never waited at (M27, ADR-065 D5): a retrieve is planned for no more than the
                    // port takes, so a running world never gets here with a port. A crane that does — saved waiting in
                    // front of a port before that rule, or carrying a trip planned before a restart that lowered
                    // outputBufferSlots — takes what it holds back into storage instead of holding the whole aisle.
                    // The reroute detaches the job from its request, which stays open with what was delivered
                    // credited, and the planner sends the rest once the port has room for it. A terminal and a
                    // production station keep the wait: somebody stands at the one, and the other's machine empties it.
                    // A fill trip carrying its filled containers is treated exactly like a retrieve here (M31): the
                    // reroute takes them into a bay of their fluid, which drains them, and the request stays open.
                    events.add((job.type() == JobType.RETRIEVE || job.type() == JobType.FILL)
                            && isWarehousePort(level, target.position())
                            ? CraneEvent.jobCancelled() : CraneEvent.outputFull());
                    return;
                }
                int delivered = head.drop(target, job.key(), drop.amount());
                sounds.onDropped(level, crane, delivered);
                events.add(CraneEvent.dropResult(delivered, drop.amount() - delivered));
            }
        }
    }

    // --- pour trips (issue #70, ADR-093) --------------------------------------------------------------------------

    /**
     * The <b>pump</b> of a tank trip at its source, in the {@code PICK} phase's last tick: for a pour or a delivery
     * exactly the planned millibuckets of the job's fluid move from the bay into the crane's tank, or nothing does (all
     * or nothing); a collect or a reclaim takes what its intake or output holds up to the planned ceiling ({@link #pump}).
     * <p>
     * The bay's own ungated {@code FluidBayBlockEntity#drain} is simulated first and must offer exactly the planned amount
     * of exactly the line's fluid, and the tank must have room for it ({@link CraneTank#room} is 0 while it holds another
     * fluid, so nothing is ever mixed); only then is the bay drained. Anything else is a pick of 0, which the state machine
     * ends as {@code ZERO_PICK}, and the planner sizes the next pour from what is really there. The handling head is
     * never touched. A crane that lost its tank answers as if its source were gone, which aborts the job before the pick.
     */
    private void performPump(Level level, CraneEffect.PerformPick<ItemKey, RackPosition> pick,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        TransportJob<ItemKey, RackPosition> job = pick.job();
        if (!crane.hasTank()) {
            events.add(CraneEvent.sourceMissing());
            return;
        }
        TransferContexts.Resolution source = TransferContexts.resolve(level, crane.warehouse(), pick.source(),
                job.sourceKind(), job);
        switch (source.status()) {
            case UNLOADED -> {
                // No answer: the machine repeats the pump in the next unpaused tick.
            }
            case MISSING -> events.add(CraneEvent.sourceMissing());
            case AVAILABLE -> {
                if (job.isTankReturn()) {
                    // A tank return trip pumps nothing: it takes on what the tank already holds of its fluid.
                    events.add(CraneEvent.pickResult(adoptTankFluid(job, pick.amount())));
                    return;
                }
                int pumped = pump(level, source.context().orElseThrow().position(), job, pick.amount());
                sounds.onPumped(level, crane, pumped);
                events.add(CraneEvent.pickResult(pumped));
            }
        }
    }

    /**
     * The pick of a tank return trip ({@code TransportJob#tankReturn}, final review fix): the millibuckets of the job's
     * fluid the tank holds, at most {@code amount}, become the job's to pour back into the bay. Nothing moves; 0 when the
     * tank no longer holds that fluid, which ends the trip like an empty pick.
     */
    private int adoptTankFluid(TransportJob<ItemKey, RackPosition> job, int amount) {
        Optional<FluidKey> fluid = fluidOf(job);
        CraneTank tank = crane.tank();
        if (amount < 1 || fluid.isEmpty() || !crane.hasTank() || !tank.fluid().equals(fluid))
            return 0;
        return Math.min(amount, tank.millibuckets());
    }

    /**
     * The pump itself, through the source's {@link CraneFluidPort} (issue #77, ADR-094).
     * <p>
     * A {@link JobType#POUR} and a {@link JobType#TANK_DELIVER} pump from a fluid bay <b>all or nothing</b>: the port
     * must offer exactly the planned amount, because the pour ledger booked exactly that much at the bay
     * ({@code PourLedger#reservedAtBay}), and a partial pump would leave the ledger and the bay disagreeing. A
     * {@link JobType#TANK_COLLECT} and a {@link JobType#TANK_RECLAIM} take what is there up to the planned ceiling and
     * the tank's room ({@link IntakeTrip#pumpAmount}): a pipe may still be filling the intake, and the rest is the next
     * trip's. Either way the port is simulated first; a real drain that contradicts its simulation in the same tick is
     * given back and the pump moves nothing.
     */
    private int pump(Level level, BlockPos sourcePos, TransportJob<ItemKey, RackPosition> job, int amount) {
        Optional<FluidKey> fluid = fluidOf(job);
        if (amount < 1 || fluid.isEmpty() || !(level.getBlockEntity(sourcePos) instanceof CraneFluidPort port))
            return 0;
        CraneTank tank = crane.tank();
        boolean partial = job.type() == JobType.TANK_COLLECT || job.type() == JobType.TANK_RECLAIM;
        int wanted;
        if (partial) {
            wanted = IntakeTrip.pumpAmount(port.craneDrain(fluid.get(), amount, true), amount,
                    tank.room(fluid.get()));
            if (wanted < 1)
                return 0;
        } else {
            if (tank.room(fluid.get()) < amount)
                return 0;
            if (port.craneDrain(fluid.get(), amount, true) != amount)
                return 0;
            wanted = amount;
        }
        int drained = port.craneDrain(fluid.get(), wanted, false);
        if (drained != wanted) {
            // The port contradicted its own simulation in the same tick: give back what it handed out, move nothing.
            if (drained > 0)
                port.cranePour(fluid.get(), drained, false);
            LOGGER.warn("Fluid bay at {} offered {} mB of {} but drained {}; the crane at {} pumped nothing", sourcePos,
                    wanted, fluid.get(), drained, crane.getBlockPos());
            return 0;
        }
        crane.setTankContent(fluid, tank.millibuckets() + wanted);
        return wanted;
    }

    /**
     * The <b>pour</b> of a pour trip, in the {@code DROP} phase's last tick: at the production station into the
     * compartment of the line's fluid ({@code WarehouseProductionBlockEntity#pourIntoTank}), or, after a reroute, back
     * into a fluid bay ({@code FluidBayBlockEntity#fill}), each simulated first. What fits is poured and the rest is
     * answered as left over, so the state machine's existing rule makes the crane wait at a station that is still owed
     * the rest ({@code WAITING_FOR_TARGET}) and reroutes it anywhere else. A tank that no longer holds what the job says
     * is never poured from: the job follows the tank ({@link #reconcileHeadWithJob}) and the drop is retried.
     */
    private void performPour(Level level, CraneEffect.PerformDrop<ItemKey, RackPosition> drop,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        TransportJob<ItemKey, RackPosition> job = drop.job();
        int held = drop.amount();
        Optional<FluidKey> fluid = fluidOf(job);
        CraneTank tank = crane.tank();
        if (!crane.hasTank() || fluid.isEmpty() || !tank.fluid().equals(fluid) || tank.millibuckets() < held) {
            reconcileHeadWithJob(level);
            return;
        }
        TransferContexts.Resolution resolution = TransferContexts.resolve(level, crane.warehouse(), drop.target(),
                job.targetKind(), job);
        switch (resolution.status()) {
            case UNLOADED -> {
                // No answer: the machine repeats the pour in the next unpaused tick.
            }
            case MISSING -> events.add(CraneEvent.targetMissing());
            case AVAILABLE -> {
                int poured = pour(level, resolution.context().orElseThrow().position(), fluid.get(), held);
                if (poured > 0)
                    crane.setTankContent(fluid, tank.millibuckets() - poured);
                sounds.onPoured(level, crane, poured);
                events.add(CraneEvent.dropResult(poured, held - poured));
            }
        }
    }

    /**
     * Keeps {@link #pourPreviewMb} in step with the phase: worked out once when the {@code DROP} phase of a pour trip
     * starts (or on the first tick after a reload inside it), by the same simulation the pour runs at the phase's end,
     * and cleared in every other phase. One simulated fill per pour, never a scan; a change is synced.
     */
    private void updatePourPreview(Level level, CraneState<ItemKey, RackPosition> state) {
        Optional<TransportJob<ItemKey, RackPosition>> job = state.job();
        boolean pouring = state.phase() == CranePhase.DROP && job.isPresent() && job.get().type().carriesFluid()
                && job.get().picked();
        if (!pouring) {
            if (pourPreviewMb != NO_POUR_PREVIEW) {
                pourPreviewMb = NO_POUR_PREVIEW;
                syncRequested = true;
            }
            return;
        }
        if (pourPreviewMb != NO_POUR_PREVIEW)
            return;
        Optional<FluidKey> fluid = fluidOf(job.get());
        int held = job.get().heldAmount();
        if (fluid.isEmpty() || !crane.hasTank() || !crane.tank().fluid().equals(fluid)
                || crane.tank().millibuckets() < held)
            return;
        TransferContexts.Resolution resolution = TransferContexts.resolve(level, crane.warehouse(), job.get().target(),
                job.get().targetKind(), job.get());
        if (resolution.status() != TransferContexts.Status.AVAILABLE)
            return;
        pourPreviewMb = simulatePour(level, resolution.context().orElseThrow().position(), fluid.get(), held);
        syncRequested = true;
    }

    /** What {@link #pour} would move now, without moving anything. */
    private static int simulatePour(Level level, BlockPos targetPos, FluidKey fluid, int held) {
        if (!(level.getBlockEntity(targetPos) instanceof CraneFluidPort port))
            return 0;
        return Math.max(0, Math.min(held, port.cranePour(fluid, held, true)));
    }

    /**
     * The pour through the target's {@link CraneFluidPort} (issue #77): a station's compartment, a fluid output, or a
     * fluid bay after a reroute. What fits by simulation is poured; a partial pour is allowed.
     */
    private static int pour(Level level, BlockPos targetPos, FluidKey fluid, int held) {
        if (!(level.getBlockEntity(targetPos) instanceof CraneFluidPort port))
            return 0;
        int fits = Math.min(held, port.cranePour(fluid, held, true));
        return fits > 0 ? Math.max(0, Math.min(fits, port.cranePour(fluid, fits, false))) : 0;
    }

    /** The fluid a pour trip carries: the one its key, the fluid's filled bucket, holds ({@link TankJobs#fluidOf}). */
    private static Optional<FluidKey> fluidOf(TransportJob<ItemKey, RackPosition> job) {
        return TankJobs.fluidOf(job);
    }

    /**
     * A pour trip on a crane whose tank was taken out by other means than a wrench (a command, a test; a wrench is
     * refused while the job is a pour): before the pump the job is aborted like one whose source vanished; after it, the
     * job follows the empty tank, which logs the lost millibuckets once, and the loaded-state repair ends it at once.
     */
    private void checkPourHasATank(Level level) {
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.craneState().job();
        if (job.isEmpty() || !job.get().type().carriesFluid() || crane.hasTank())
            return;
        if (!job.get().picked()) {
            apply(level, CraneEvent.sourceMissing());
        } else if (job.get().heldAmount() > 0) {
            reconcileHeadWithJob(level);
            resumePending = true;
        }
    }

    /**
     * The <b>container exchange</b> half of a drop (M30, issue #21, D1): the head gives up the containers it carries at
     * {@code target} and takes back the item that target turns them into — a filled container becomes fluid in a fluid
     * bay's tank and an empty container in the head.
     * <p>
     * The item to expect back is not guessed and not configured: it comes from a <b>simulated exchange in this same
     * tick</b>, which is exactly the contract {@link TransferContext#exchange} documents, and the head then performs
     * only that swap and refuses anything else. The simulation is wrapped like {@link #simulateInsert} already is,
     * because a location is foreign code and a {@code RuntimeException} out of it must not reach the state machine; the
     * head catches both of its own calls itself.
     * <p>
     * A refusal — no plan, or a plan the real call did not honour — is reported as a drop that delivered nothing. That
     * is the truth (nothing moved) and it needs no new failure path: the machine retracts and the existing ladder
     * reroutes the carry with this target excluded, which is what a full bay, a wrong fluid and a bay with less than one
     * whole container of room all look like.
     * <p>
     * <b>Except on one defensive path, where a refusal did move something.</b> A location that contradicted its own
     * plan in the same tick has the head give up the containers it can account for and spill what came back
     * <i>there</i>, rather than hold two item keys ({@code ExchangeDecision.Action#SALVAGE}), and still answers 0. The
     * head is then empty of the containers while the job still claims them, so the job is made to follow the head in
     * this very tick — the same answer every other broken contract gets here — instead of spending a reroute and a
     * capacity reservation on items that no longer exist. Unreachable with this mod's own bay, whose real call and
     * simulated call are the same arithmetic; a modded container whose two probe drains disagree can reach it.
     */
    private void performExchange(Level level, TransportJob<ItemKey, RackPosition> job, TransferContext target,
            int amount, Deque<CraneEvent<ItemKey, RackPosition>> events) {
        TransferContext.ContainerExchange planned = simulateExchange(target, job.key(), amount);
        int exchanged = planned == null ? 0 : crane.head().exchange(target, job.key(), planned.result(), amount);
        if (exchanged > 0) {
            sounds.onExchanged(level, crane, exchanged);
            events.add(CraneEvent.exchanged(planned.result(), exchanged));
            return;
        }
        if (crane.head().count(job.key()) != amount) {
            // Follow the head, answer nothing, retry in the next tick — exactly as the count guard above the exchange
            // branch does for an ordinary drop.
            reconcileHeadWithJob(level);
            return;
        }
        events.add(CraneEvent.dropResult(0, amount));
    }

    /**
     * The <b>fill</b> of a fill trip (M31, issue #21, ADR-073): the empty containers the head carries are filled at the
     * bay {@code target}, and the trip goes on to the station of its request.
     * <ol>
     * <li><b>Who is waiting</b>: the job's open request, its station and the filled key it asked for
     * ({@code WarehouseControllerBlockEntity#fillDestination}). No request — cancelled on the way, or no controller —
     * means no fill: nobody asked any more, and filling would turn a cancelled request into a bucket of lava nobody
     * wants. The empties are then refused like a full bay and rerouted onto a shelf.</li>
     * <li><b>What the bay would hand back</b>, from a simulated fill in this same tick, which must be <b>exactly</b> the
     * key the request asked for: a bay emptied by pipes and refilled with another fluid would otherwise hand the terminal
     * water for lava.</li>
     * <li><b>The fill</b> through the head ({@code HandlingHead#fill}), all or nothing. A refusal is answered exactly as
     * {@link #performExchange} answers one.</li>
     * </ol>
     */
    private void performFill(Level level, TransportJob<ItemKey, RackPosition> job, TransferContext target, int amount,
            Deque<CraneEvent<ItemKey, RackPosition>> events) {
        WarehouseControllerBlockEntity.FillDestination destination = crane.linkedControllerEntity()
                .flatMap(controller -> controller.fillDestination(job)).orElse(null);
        TransferContext.ContainerExchange planned = destination == null ? null
                : simulateFill(target, job.key(), amount);
        int filled = planned == null || !planned.result().equals(destination.expected()) ? 0
                : crane.head().fill(target, job.key(), destination.expected(), amount);
        if (filled > 0) {
            sounds.onExchanged(level, crane, filled);
            events.add(CraneEvent.filled(destination.expected(), filled, destination.station(), destination.kind()));
            return;
        }
        if (crane.head().count(job.key()) != amount) {
            reconcileHeadWithJob(level);
            return;
        }
        events.add(CraneEvent.dropResult(0, amount));
    }

    @Nullable
    private static TransferContext.ContainerExchange simulateFill(TransferContext target, ItemKey key, int amount) {
        try {
            return target.fill(key, amount, true).orElse(null);
        } catch (RuntimeException e) {
            LOGGER.warn("Location at {} failed while simulating a fill of {} x {}", target.position(), amount, key, e);
            return null;
        }
    }

    @Nullable
    private static TransferContext.ContainerExchange simulateExchange(TransferContext target, ItemKey key, int amount) {
        try {
            return target.exchange(key, amount, true).orElse(null);
        } catch (RuntimeException e) {
            LOGGER.warn("Location at {} failed while simulating an exchange of {} x {}", target.position(), amount, key,
                    e);
            return null;
        }
    }

    /**
     * Whether the delivery target at {@code pos} is a warehouse port, the one kind of output station the crane never
     * waits at — the same rule {@code CraneDispatch} plans retrieves by ({@code PlannerInput#roomBound}). Asked only
     * for a target that just resolved as available, so the position is loaded: one block entity lookup.
     */
    private static boolean isWarehousePort(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity;
    }

    private static int simulateInsert(TransferContext target, ItemKey key) {
        try {
            return target.simulateInsert(key, 1);
        } catch (RuntimeException e) {
            LOGGER.warn("Inventory at {} failed while simulating an insertion of {}", target.position(), key, e);
            return 0;
        }
    }

    private CraneEvent<ItemKey, RackPosition> reroute(CraneEffect.RequestReroute<ItemKey, RackPosition> request) {
        if (request.amount() < 1)
            return CraneEvent.noReroute();
        Optional<RerouteTarget<RackPosition>> target = crane.linkedControllerEntity()
                .flatMap(controller -> controller.planReroute(crane, request.job(),
                        request.failedTarget().orElse(null), request.amount()))
                .filter(candidate -> request.job().type().allowsTarget(candidate.kind()));
        if (target.isEmpty())
            return CraneEvent.noReroute();
        return CraneEvent.rerouteTo(target.get().location(), target.get().kind());
    }

    private void reportDelivered(CraneEffect.ReportDelivered<ItemKey, RackPosition> delivered) {
        // Credited to the second the window stands on, i.e. the second of the last tick it booked. The effects of a
        // tick run before its own classification, so a delivery in the first tick of a new second is credited to the
        // second before it and forgotten a second early. That is the whole error, it is under one second of
        // attribution, and it is not worth per-tick state to remove.
        deliveredThisTick = true;
        // A pour trip delivers millibuckets, which are no items (issue #70): its trip still counts on completion.
        if (!resuming && !delivered.job().type().carriesFluid())
            window.addItems(delivered.delivered());
        boolean requestOpen = crane.linkedControllerEntity()
                .map(controller -> controller.onCraneDelivered(crane, delivered.job(), delivered.target(),
                        delivered.delivered()))
                .orElse(true);
        if (!requestOpen)
            detachRequest(delivered.job().id());
    }

    /**
     * A container exchange happened (M30, issue #21, D14): the controller is told, and the dock syncs because the job
     * now carries another key and the head another item.
     * <p>
     * <b>Nothing is booked into the throughput window.</b> The window counts items that were <i>delivered</i>, and the
     * containers are still in the head; they are counted when the reroute really shelves them, which is the one moment
     * they arrive somewhere. Counting them here as well would count one bucket twice.
     */
    private void reportExchanged(CraneEffect.ReportExchanged<ItemKey, RackPosition> exchanged) {
        deliveredThisTick = true;
        crane.linkedControllerEntity().ifPresent(controller -> controller.onCraneExchanged(crane, exchanged.job(),
                exchanged.target(), exchanged.formerKey(), exchanged.amount()));
        syncRequested = true;
    }

    private void reportRerouted(CraneEffect.ReportRerouted<ItemKey, RackPosition> rerouted) {
        TransportJob<ItemKey, RackPosition> job = rerouted.job();
        if (job.requestId().isPresent())
            job = detachRequest(job.id()).orElse(job.withoutRequest());
        TransportJob<ItemKey, RackPosition> reported = job;
        crane.linkedControllerEntity().ifPresent(controller -> controller.onCraneRerouted(crane, reported));
        syncRequested = true;
    }

    /**
     * The current job serves {@code now} instead of {@code old} (issue #84, ADR-098 D8), if it serves {@code old}: the
     * owner renewed its id and the job goes on for it. Returns the job as it is now.
     */
    Optional<TransportJob<ItemKey, RackPosition>> rebindRequest(UUID old, UUID now) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        Optional<TransportJob<ItemKey, RackPosition>> job = state.job()
                .filter(current -> current.requestId().filter(old::equals).isPresent());
        if (job.isEmpty())
            return Optional.empty();
        TransportJob<ItemKey, RackPosition> rebound = job.get().withRequest(now);
        crane.setCraneState(state.withJob(rebound));
        syncRequested = true;
        return Optional.of(rebound);
    }

    /** The current job without its request, if it is job {@code jobId}. */
    private Optional<TransportJob<ItemKey, RackPosition>> detachRequest(UUID jobId) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        Optional<TransportJob<ItemKey, RackPosition>> job = state.job().filter(current -> current.id().equals(jobId));
        if (job.isEmpty())
            return Optional.empty();
        TransportJob<ItemKey, RackPosition> detached = job.get().withoutRequest();
        if (detached != job.get())
            crane.setCraneState(state.withJob(detached));
        return Optional.of(detached);
    }

    // --- observations --------------------------------------------------------------------------------------------

    /**
     * Before the pick the source and the target must exist, after it the target (M2 note (b)) — and since M21 each of
     * them must also still be somewhere the machine can <b>drive to</b> (ADR-033).
     * <p>
     * A rail broken behind the crane takes the route away, and a location with no route is reported {@code MISSING}
     * into the ladder that already exists: before the pick the job is aborted, after it the held items are rerouted,
     * and a crane that finds nowhere to put them waits in {@code HOLDING} with its items until a player puts the rail
     * back. Nothing is dropped and nothing is lost.
     * <p>
     * <b>The question is asked from the crane's own point</b>, not from its branch index ({@link RouteTable#canDrive},
     * M21 review fix). A branch that a broken rail made shorter than the crane's position still exists and is still
     * joined to its neighbours, so a branch-only question answers "reachable" while {@code CraneMotion} finds no route
     * and stands still: the machine froze in {@code TRAVEL_*} for ever, with nothing paused, nothing reported and the
     * warehouse dead because a busy crane takes no further job.
     */
    private void checkJobLocations(Level level) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        Optional<TransportJob<ItemKey, RackPosition>> current = state.job();
        if (current.isEmpty())
            return;
        TransportJob<ItemKey, RackPosition> job = current.get();
        WarehouseLayout warehouse = crane.warehouse();
        RouteTable routes = warehouse.routes();
        int from = state.pose().branch();
        double fromX = state.pose().x();
        switch (state.phase()) {
            case TRAVEL_TO_SOURCE, EXTEND_SOURCE, PICK -> {
                if (job.picked())
                    return;
                if (isMissing(level, warehouse, routes, from, fromX, job.source(), job.sourceKind(), job))
                    apply(level, CraneEvent.sourceMissing());
                else if (isMissing(level, warehouse, routes, from, fromX, job.target(), job.targetKind(), job))
                    apply(level, CraneEvent.targetMissing());
            }
            case TRAVEL_TO_TARGET, EXTEND_TARGET, WAITING_FOR_TARGET -> {
                if (job.heldAmount() > 0
                        && isMissing(level, warehouse, routes, from, fromX, job.target(), job.targetKind(), job))
                    apply(level, CraneEvent.targetMissing());
            }
            default -> {
                // Retracting, transferring at the target, rerouting or holding: nothing to validate.
            }
        }
    }

    /**
     * Whether a stop is gone, of the wrong kind, or on rails the machine standing at {@code (from, fromX)} can no
     * longer drive to. A fluid output that is the job's target is also missing once it no longer accepts the job's
     * delivery ({@code TransferContexts#ofFluidStation}, issue #77), so a crane waiting there reroutes into a bay.
     */
    private static boolean isMissing(Level level, WarehouseLayout warehouse, RouteTable routes, int from, double fromX,
            RackPosition rack, LocationKind kind, TransportJob<ItemKey, RackPosition> job) {
        if (!routes.canDrive(from, fromX, rack.branch(), rack.x()))
            return true;
        return TransferContexts.resolve(level, warehouse, rack, kind, job).status()
                == TransferContexts.Status.MISSING;
    }

    /**
     * Logs once that the server config stops every stacker crane. Without this a zero speed factor looks exactly like a
     * missing shaft: goggles say "paused" and nothing ever moves, with no hint in any log.
     */
    private static void warnAboutZeroSpeedFactorOnce(CraneKinematics.Params kinematics) {
        if (zeroSpeedFactorLogged)
            return;
        zeroSpeedFactorLogged = true;
        LOGGER.warn("Stacker cranes cannot move: the server config sets {} to 0 (wareworks-server.toml). Every crane "
                + "stays paused until a positive value is configured.", kinematics.zeroFactorNames());
    }

    /** A starting server may warn about a zero speed factor again ({@link #zeroSpeedFactorLogged}). */
    static void onServerStarting() {
        zeroSpeedFactorLogged = false;
    }

    /**
     * A zero speed factor in the config, no rotation, overstressed, or the aisle column under the crane or the current
     * stop is not loaded. This observes the world; {@link CranePauseDecision} holds the order in which the reasons win
     * (pure, JUnit). The chunk check is skipped for a stopped crane, which has a reason already.
     */
    private CranePauseReason pauseReasonFor(Level level, CraneSpeeds speeds, CraneKinematics.Params kinematics) {
        boolean stopped = speeds.isStopped();
        CranePauseReason reason = CranePauseDecision.reasonFor(stopped, kinematics.hasZeroFactor(),
                stopped && crane.isOverStressed(), stopped || stopChunksLoaded(level));
        if (reason == CranePauseReason.SPEED_FACTOR_ZERO)
            warnAboutZeroSpeedFactorOnce(kinematics);
        return reason;
    }

    /**
     * Whether the aisle column under the crane and the location of its current stop are loaded — and, for a stop whose
     * items live in the block <b>behind</b> the rack position, that block too. True without a job or in a phase with no
     * stop: there is nothing the crane would touch.
     * <p>
     * Which stops those are is derived from the job, not from the location kind alone (M18 review): a storage location's
     * inventory is one such block, and so is the machine a {@link JobType#COLLECT} job fetches out of — the same geometry
     * one block away from the aisle, but reached through a port, whose kind is {@link LocationKind#OUTPUT}. Missing it
     * left the crane in {@code PICK} for ever with {@code pauseReason} {@code NONE} whenever the machine's chunk unloaded
     * mid-job, because {@code performPick} deliberately answers nothing while the source is unloaded.
     * <p>
     * The kind is not the <b>last</b> word either: a storage location whose inventory is its own block is read where
     * it stands, so nothing behind it has to be loaded ({@link #readsBehindRack}, M30 review fix).
     */
    private boolean stopChunksLoaded(Level level) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        Optional<TransportJob<ItemKey, RackPosition>> job = state.job();
        if (job.isEmpty())
            return true;
        WarehouseLayout warehouse = crane.warehouse();
        // The column under the crane is on the aisle the crane is named on, which is not the dock's own once it has
        // turned a corner (ADR-033).
        int branch = Math.min(state.pose().branch(), warehouse.branchCount() - 1);
        int column = Math.max(0, (int) Math.round(state.pose().x()));
        if (!level.isLoaded(warehouse.aislePos(branch, Math.min(column, warehouse.branch(branch).geometry().length()))))
            return false;
        RackPosition stop;
        boolean reachesBehindRack;
        switch (state.phase()) {
            case TRAVEL_TO_SOURCE, EXTEND_SOURCE, PICK, RETRACT_SOURCE -> {
                stop = job.get().source();
                reachesBehindRack = job.get().sourceKind() == LocationKind.STORAGE
                        || job.get().type() == JobType.COLLECT;
            }
            case TRAVEL_TO_TARGET, EXTEND_TARGET, DROP, RETRACT_TARGET, WAITING_FOR_TARGET -> {
                stop = job.get().target();
                // A collect job's targets are storage and input only (JobType), so no target ever reaches through a port.
                reachesBehindRack = job.get().targetKind() == LocationKind.STORAGE;
            }
            default -> {
                return true;
            }
        }
        BlockPos pos = warehouse.rackPos(stop);
        if (!level.isLoaded(pos))
            return false;
        return !reachesBehindRack || !readsBehindRack(level, pos)
                || level.isLoaded(pos.relative(warehouse.sideDirection(stop)));
    }

    /**
     * Whether the stop at {@code pos} really reads the block <b>behind</b> the rack position, i.e. whether its
     * inventory stands somewhere else (M30 review fix, issue #21).
     * <p>
     * Every storage location the crane knew before M30 is a warehouse interface, whose items live in the block it is
     * attached to, so the kind alone was the whole answer. A <b>fluid bay is its own tank</b>: it holds no items,
     * offers no item handler and has nothing attached ({@code TransferContexts.resolve}), so requiring the chunk of
     * the block behind it would pause a crane mid-job for a block it never touches. The question is therefore asked of
     * the member rather than of the kind, which is what the rule has always meant; the position itself is loaded by
     * the time this is called, so reading its block entity costs nothing.
     */
    private static boolean readsBehindRack(Level level, BlockPos pos) {
        return !(level.getBlockEntity(pos) instanceof StorageMember storage) || !storage.attachedPos().equals(pos);
    }

    /**
     * A crane that rests (idle, holding, rerouting) outside a shrunken aisle moves back into it
     * ({@code docs/stacker-crane.md} §3: the crane clamps its targets), and one whose aisle left the warehouse
     * altogether is put back onto the aisle at the dock ({@link #recoverLostAisle}). Job targets outside the aisle are
     * reported as missing by the location check instead.
     */
    private void keepRestingCraneOnTheRails(Level level) {
        CranePhase phase = crane.craneState().phase();
        if (phase != CranePhase.IDLE && phase != CranePhase.HOLDING && phase != CranePhase.REROUTE)
            return;
        NetworkGeometry network = crane.networkGeometry();
        recoverLostAisle(level, network);
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        CranePose target = state.target();
        // The aisle the crane rests on, not the dock's own: clamping a crane parked round a corner against the first
        // aisle's length would drive it somewhere it never was (ADR-033).
        if (target.branch() >= network.branchCount())
            return; // still not on this warehouse (no dock aisle to fall back to): the location check reports it
        BranchGeometry branch = network.branch(target.branch());
        double x = Mth.clamp(target.x(), 0.0, branch.length());
        double y = Mth.clamp(target.y(), 0.0, network.height() - 1.0);
        if (x != target.x() || y != target.y())
            crane.setCraneState(state.withTarget(target.withXY(x, y)));
    }

    /**
     * A resting crane whose aisle the warehouse no longer has goes back onto the aisle at the dock
     * ({@code WarehouseLayout#parkedAtDock}, M21 review fix, ADR-033).
     * <p>
     * <b>Why it has to happen at all.</b> Nothing else in the mod ever writes a pose's branch, so a crane parked round
     * a corner whose rail a player breaks keeps naming an aisle that is gone — and from there every route is empty and
     * every job is planned, taken and aborted again a few ticks later, for ever, with no line anywhere saying why. The
     * machine is <b>already drawn</b> on the aisle at the dock (a label of a branch that is gone names no line of
     * blocks, so {@code WarehouseLayout#railOffset} falls back), so this moves nothing a player can see; it only makes
     * the crane's state agree with the picture, and gives it rails it can drive on again.
     * <p>
     * A crane that holds items is recovered too, and deliberately: it then plans a reroute it can really drive and
     * puts the items away, instead of standing in {@code HOLDING} with them until the rail comes back.
     */
    private void recoverLostAisle(Level level, NetworkGeometry network) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        CranePose pose = state.pose();
        CranePose target = state.target();
        boolean poseLost = pose.branch() >= network.branchCount();
        boolean targetLost = target.branch() >= network.branchCount();
        if (!poseLost && !targetLost)
            return;
        // A warehouse always has the aisle at its dock, even when that aisle has no rails at all, so there is always
        // somewhere legal to put the machine. Only a label that really names nothing is rewritten: a crane standing
        // perfectly well on an aisle it still has must not be moved because its target vanished.
        CraneState<ItemKey, RackPosition> next = state;
        if (poseLost) {
            // A member goes back to its own dock, which is where it is drawn once its aisle is gone (issue #14).
            CranePose parked = crane.parkedAtOwnDock(pose);
            next = next.withPoses(parked, parked);
            LOST_AISLE_RECOVERIES.incrementAndGet();
            crane.countLostAisleRecovery();
            if (lostAisles.tryLog(level.getGameTime()))
                LOGGER.info("Stacker crane at {}: its aisle {} is no longer part of the warehouse, so the machine is "
                        + "back on the aisle at the dock at position {}", crane.getBlockPos(), pose.branch(),
                        parked.x());
        }
        if (targetLost)
            next = next.withTarget(crane.parkedAtOwnDock(target));
        crane.setCraneState(next);
        syncRequested = true;
    }

    /**
     * Makes the job follow the real handling head: items of other keys are dropped at the dock (never deleted), and a
     * job whose held amount differs from the head's count of its key is rewritten as picked with exactly that amount
     * held (the planned amount grows if needed). Used after loading untrusted data and after a contract violation.
     */
    private void reconcileHeadWithJob(Level level) {
        CraneState<ItemKey, RackPosition> state = crane.craneState();
        HandlingHead head = crane.head();
        // A pour trip carries nothing in the head (issue #70): every item there belongs to no job.
        boolean pour = state.job().filter(current -> current.type().carriesFluid()).isPresent();
        Optional<ItemKey> jobKey = pour ? Optional.empty() : state.job().map(TransportJob::key);
        long stray = head.spill(level, crane.getBlockPos(), key -> jobKey.map(jobItem -> !jobItem.equals(key)).orElse(true));
        if (stray > 0)
            LOGGER.warn("Stacker crane at {} held {} items that belong to no job; dropped them at the dock",
                    crane.getBlockPos(), stray);
        if (state.job().isEmpty())
            return;
        TransportJob<ItemKey, RackPosition> job = state.job().get();
        if (pour) {
            reconcileTankWithJob(state, job);
            return;
        }
        int held = head.count(job.key());
        if (held == job.heldAmount())
            return;
        int delivered = job.picked() ? job.deliveredAmount() : 0;
        int picked = (int) Math.min(Integer.MAX_VALUE, (long) delivered + held);
        TransportJob<ItemKey, RackPosition> adjusted = new TransportJob<>(job.id(), job.type(), job.source(),
                job.target(), job.targetKind(), job.key(), Math.max(job.plannedAmount(), picked), job.requestId(), true,
                picked, delivered);
        LOGGER.warn("Stacker crane at {}: job {} expected {} held items but the head holds {}; following the head",
                crane.getBlockPos(), job.id(), job.heldAmount(), held);
        crane.setCraneState(state.withJob(adjusted));
        syncRequested = true;
    }

    /**
     * {@link #reconcileHeadWithJob} for a pour trip: the job follows the <b>tank</b>, never the head (issue #70). Before
     * the pump the tank's contents are not the job's, so nothing changes. After it the job holds what the tank still has
     * of the job's fluid, never more than it held: a tank taken out (or one that holds another fluid now) leaves the job
     * holding less, and the lost millibuckets are logged once, naming the fluid. Fluid the tank held before the pump
     * (a tank item fitted with fluid in it) stays the tank's and is never credited to the job.
     */
    private void reconcileTankWithJob(CraneState<ItemKey, RackPosition> state, TransportJob<ItemKey, RackPosition> job) {
        if (!job.picked())
            return;
        Optional<FluidKey> fluid = fluidOf(job);
        CraneTank tank = crane.tank();
        int inTank = crane.hasTank() && fluid.isPresent() && tank.fluid().equals(fluid) ? tank.millibuckets() : 0;
        int held = Math.min(inTank, job.heldAmount());
        if (held == job.heldAmount())
            return;
        LOGGER.info("Stacker crane at {}: pour job {} lost {} mB of {} ({}); it goes on with {} mB",
                crane.getBlockPos(), job.id(), job.heldAmount() - held, fluid.map(FluidKey::toString).orElse("?"),
                crane.hasTank() ? "the tank no longer holds them" : "the tank was taken out with them", held);
        int delivered = job.deliveredAmount();
        TransportJob<ItemKey, RackPosition> adjusted = new TransportJob<>(job.id(), job.type(), job.source(),
                job.target(), job.targetKind(), job.key(), job.plannedAmount(), job.requestId(), true, delivered + held,
                delivered);
        crane.setCraneState(state.withJob(adjusted));
        syncRequested = true;
    }
}
