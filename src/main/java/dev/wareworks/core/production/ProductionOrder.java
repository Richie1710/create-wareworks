package dev.wareworks.core.production;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

/**
 * One production order ({@code docs/warehouse-system.md} §3.5, ADR-024): bring the ingredients of a pattern to a
 * production station, wait for the player's machine to turn them into the result, and count the result as it arrives
 * back in the warehouse through a normal warehouse input.
 * <p>
 * <b>Wareworks never crafts and never invents items.</b> This record only tracks what was promised, what was delivered
 * and what came back; every item movement is a real crane job, and the result is only ever <i>observed</i> in the stock
 * index ({@link #withResultStock}).
 * <p>
 * <b>The state machine</b> is pure and complete ({@link ProductionOrderState}), which is why it is unit tested without a
 * game:
 * <ul>
 * <li>{@link #withDelivered} counts a crane drop at the station; once every line is complete the order is
 * {@link ProductionOrderState#DELIVERED};</li>
 * <li>{@link #withIngredientsTaken} moves a delivered order to {@link ProductionOrderState#WAITING_FOR_RESULT} when the
 * station's buffer no longer holds the ingredients, i.e. the machine really took them;</li>
 * <li>{@link #withResultStock} accumulates the <b>increases</b> of the result's stock (never the level itself, which
 * also falls when the crane serves a request) and completes the order once {@link #resultAmount()} of them were
 * seen. An <b>automatic</b> order is deliberately not counted this way ({@link #countsStockLevels()}): see
 * {@link #withStored};</li>
 * <li>{@link #withStored} counts result items the warehouse really <b>stored out of one of its own warehouse
 * inputs</b> — the route the product of a pattern takes back into the racks. This is the only channel an automatic
 * order is completed by, because its completion decides whether a rule's safety stop fires;</li>
 * <li>{@link #timedOutAt} ends an order that made no progress for the configured timeout, {@link #cancelled} ends one a
 * player gave up on. Both release what is still promised and neither takes anything back: ingredients a machine has
 * already swallowed are gone ({@link ProductionOrderState#handedIngredientsOver()}).</li>
 * </ul>
 * Every progress step pushes the deadline out, so a slow machine is not killed mid-run while a stuck order still ends.
 *
 * @param id             stable identity, also across restarts
 * @param station        the production station the ingredients go to
 * @param result         the item the machine is expected to make
 * @param resultAmount   how many of it this order waits for
 * @param lines          one {@link SupplyLine} per ingredient, each with its own id
 * @param state          where the order stands
 * @param deadlineTick   game time at which an order without progress times out
 * @param produced       result items observed since the order started
 * @param resultStockSeen the result's stock level at the last observation, the baseline of {@link #produced}
 * @param backingRequest the retrieval request this order was created for, so a lost order can give that request its
 *                       unproducible amount back; empty for an order nobody is waiting on
 * @param promisedToRequest result items {@link #backingRequest()} waits for from this order, {@code 0..resultAmount}
 *                       (0 without a backing request). A pattern makes <b>whole runs</b>, so an order regularly yields
 *                       more than was asked for; that surplus simply lands in stock and was promised to nobody.
 *                       Keeping the promise apart from {@link #resultAmount()} is what stops a failed order from
 *                       taking items off its request that production was never going to deliver for it
 *                       ({@link #unfulfilledPromise()}, {@code docs/warehouse-system.md} §3.5.3)
 * @param restock        whether the <b>warehouse itself</b> started this order to refill a stock rule's minimum
 *                       (M15 part 2, issue #3) rather than a player or a redstone request asking for the result. It
 *                       is an explicit flag and not "has no backing request", because an ordinary order loses its
 *                       request when that request is served or cancelled ({@link #withoutBackingRequest()}) and would
 *                       otherwise turn into an automatic one — which would let a player's own cancellation trip the
 *                       safety stop of a rule that never ordered anything
 * @param parentLine     the {@link SupplyLine} of <b>another</b> order this one makes its product for: the single
 *                       field that turns a flat list of orders into a production plan (M20, ADR-032). An order with a
 *                       parent line is a <b>step</b> of a chain ({@link #isStep()}) — the planks a chest is waiting
 *                       for — and empty for everything else, so an order saved before M20 reads back as exactly what
 *                       it was ({@code ControllerPersistence}). It names a <i>line</i> and not an order, because a
 *                       line id is what {@link ProductionOrders#byLine} already resolves, what a {@code SUPPLY} job
 *                       already carries, and what names precisely <b>which</b> ingredient of the parent is being made;
 *                       a (parent, key) pair could disagree with the parent's own lines, a line id cannot.
 *                       A step is never automatic: {@link #restock()} and this are mutually exclusive, and the parent
 *                       link wins, so no crafted save can describe an order that feeds a parent <i>and</i> trips a
 *                       rule's safety stop
 * @param selectorReturn the return input of the Recipe Selector station this order was created at (ADR-085): the one
 *                       warehouse input whose arrivals may complete it ({@link ProductionOrders#observeStored}). Empty
 *                       for every other order, and for a selector order whose station had no return input yet when it
 *                       was created ({@link #withSelectorReturn}); such an order is credited by nothing until it has one
 * @param selectorRuns   the runs a selector order waits for ({@link ProductionPattern#runsFor} at creation, lowered
 *                       only by {@link #trimmedToDelivered}); greater than 0 exactly when the order is
 *                       {@linkplain #selectorBound() selector-bound}, 0 for every other order. It is the order's own
 *                       record of its pattern's yield, so neither a probe cap nor a trim ever reads the station's
 *                       current pattern
 * @param resultFluid    the fluid the machine is expected to make (issue #82, ADR-096), by registry id; empty for an
 *                       item order, which is every order before ADR-096. Exactly one of {@code result} and this is
 *                       present: for a fluid order {@code result} is {@code null} and {@link #result()} throws, and
 *                       {@link #resultAmount()}, {@link #produced()}, {@link #promisedToRequest()} and
 *                       {@link #outstandingResult()} are millibuckets. What an order makes is asked through
 *                       {@link #made()}. A fluid order is completed only by fluid a crane collected out of a Fluid
 *                       Intake into a bay ({@link ProductionOrders#observeStoredFluid}), never by a stock level
 *                       ({@link #countsStockLevels()}); it is never selector-bound, but it may be automatic: a Stock
 *                       Keeper's fluid row restocks its fluid through a fluid-result pattern (issue #83, ADR-097)
 * @param <K>            item key type
 * @param <L>            location type
 */
public record ProductionOrder<K, L>(UUID id, L station, @Nullable K result, int resultAmount,
                                    List<SupplyLine<K>> lines, ProductionOrderState state, long deadlineTick,
                                    long produced, long resultStockSeen, Optional<UUID> backingRequest,
                                    long promisedToRequest, boolean restock, Optional<UUID> parentLine,
                                    Optional<L> selectorReturn, int selectorRuns, Optional<String> resultFluid) {
    /**
     * A {@link #resultStockSeen()} that means "no baseline yet": {@link #observableGain} answers 0 for it and the next
     * observation adopts the level that is really there instead of counting all of it as progress. It is what
     * {@link #withoutParentLine()} leaves behind, because a step is counted by arrivals only and therefore never kept a
     * baseline at all.
     */
    public static final long BASELINE_PENDING = Long.MAX_VALUE;
    /**
     * Supply lines one order may hold: every ingredient of a pattern, each choice paid with up to
     * {@value ChoiceAllocator#MAX_KEYS_PER_CHOICE} kinds (ADR-082). Bounds the save data as well.
     */
    public static final int MAX_LINES = ProductionPattern.MAX_INGREDIENTS * ChoiceAllocator.MAX_KEYS_PER_CHOICE;

    public ProductionOrder {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(resultFluid, "resultFluid");
        if ((result == null) == resultFluid.isEmpty())
            throw new IllegalArgumentException("a production order makes exactly one item or one fluid");
        resultFluid.ifPresent(Made::fluid);
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(backingRequest, "backingRequest");
        Objects.requireNonNull(parentLine, "parentLine");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        if (lines.isEmpty())
            throw new IllegalArgumentException("a production order needs at least one ingredient line");
        if (lines.size() > MAX_LINES)
            throw new IllegalArgumentException("a production order holds at most " + MAX_LINES + " lines: "
                    + lines.size());
        if (resultAmount < 1)
            throw new IllegalArgumentException("resultAmount must be at least 1: " + resultAmount);
        produced = Math.max(0L, produced);
        resultStockSeen = Math.max(0L, resultStockSeen);
        // Nobody to give anything back to means nothing is promised; and an order can never owe a request more than
        // the whole run yields.
        promisedToRequest = backingRequest.isEmpty() ? 0L
                : Math.max(0L, Math.min(promisedToRequest, resultAmount));
        // An automatic order is one nobody asked for: the two can never both be true, so save data cannot describe an
        // order that would both refund a request and trip a rule's safety stop.
        if (restock && backingRequest.isPresent())
            restock = false;
        // Nor can an order be a step of a chain and an automatic one at the same time (M20). The parent link wins,
        // because a save-integrity failure must not be able to arm the safety stop of a rule that ordered nothing:
        // a step is cancelled on a broken save (ProductionOrders#validatePlans) and cancelling an automatic order is
        // exactly what pauses an item.
        if (restock && parentLine.isPresent())
            restock = false;
        // A selector order is one with runs to wait for (ADR-085); a return input without them binds nothing, so save
        // data cannot describe an order that only its return input could complete and that waits for no run.
        Objects.requireNonNull(selectorReturn, "selectorReturn");
        if (selectorRuns <= 0) {
            selectorRuns = 0;
            selectorReturn = Optional.empty();
        }
        // A fluid order is never selector-bound (issue #82, ADR-096): a selector station offers no fluid pattern, so
        // save data cannot describe one. It may be automatic (issue #83, ADR-097): a keeper's fluid row restocks its
        // fluid through a fluid-result pattern; the backing-request and parent-line clamps above still apply.
        if (resultFluid.isPresent()) {
            selectorRuns = 0;
            selectorReturn = Optional.empty();
        }
    }

    /**
     * An item order (every order before ADR-096): {@code result} is the item it waits for.
     */
    public ProductionOrder(UUID id, L station, K result, int resultAmount, List<SupplyLine<K>> lines,
            ProductionOrderState state, long deadlineTick, long produced, long resultStockSeen,
            Optional<UUID> backingRequest, long promisedToRequest, boolean restock, Optional<UUID> parentLine,
            Optional<L> selectorReturn, int selectorRuns) {
        this(id, station, Objects.requireNonNull(result, "result"), resultAmount, lines, state, deadlineTick,
                produced, resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn,
                selectorRuns, Optional.empty());
    }

    /**
     * An order that is not bound to a Recipe Selector station: every order created before ADR-085, and every order
     * created at a station without a selector.
     */
    public ProductionOrder(UUID id, L station, K result, int resultAmount, List<SupplyLine<K>> lines,
            ProductionOrderState state, long deadlineTick, long produced, long resultStockSeen,
            Optional<UUID> backingRequest, long promisedToRequest, boolean restock, Optional<UUID> parentLine) {
        this(id, station, Objects.requireNonNull(result, "result"), resultAmount, lines, state, deadlineTick,
                produced, resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, Optional.empty(), 0,
                Optional.empty());
    }

    /**
     * The item this order waits for.
     *
     * @throws IllegalStateException for an order that makes a fluid: use {@link #made()} or {@link #itemResult()}
     */
    @Override
    public K result() {
        if (result == null)
            throw new IllegalStateException("makes a fluid: use made()");
        return result;
    }

    /** What this order makes: its item, or its fluid (issue #82). */
    public Made<K> made() {
        return result != null ? Made.item(result) : Made.fluid(resultFluid.get());
    }

    /** Whether this order makes {@code target}; an item and a fluid never match, not even a fluid's own bucket. */
    public boolean makes(Made<K> target) {
        return made().equals(Objects.requireNonNull(target, "target"));
    }

    /** Whether this order makes a fluid, counted in millibuckets. */
    public boolean makesFluid() {
        return resultFluid.isPresent();
    }

    /** The item this order makes, empty for a fluid order. */
    public Optional<K> itemResult() {
        return Optional.ofNullable(result);
    }

    /**
     * A new order for {@code runs} runs of {@code pattern} at {@code station}.
     *
     * @param lineIds        creates the id of every ingredient line (the id a {@code SUPPLY} job then carries)
     * @param now            current game time
     * @param timeoutTicks   ticks without progress after which the order times out
     * @param resultStockNow the result's stock right now, the baseline the produced amount is counted from
     * @param backingRequest the retrieval request waiting for this result, or {@code null}
     * @throws IllegalArgumentException if {@code runs < 1}
     */
    public static <K, L> ProductionOrder<K, L> start(UUID id, L station, ProductionPattern<K> pattern, int runs,
            Supplier<UUID> lineIds, long now, long timeoutTicks, long resultStockNow, @Nullable UUID backingRequest) {
        return start(id, station, pattern, runs, lineIds, now, timeoutTicks, resultStockNow, backingRequest,
                pattern == null ? 0L : pattern.resultFor(Math.max(1, runs)));
    }

    /**
     * A new order that promises {@code promisedToRequest} of its result to {@code backingRequest}; see
     * {@link #start(UUID, Object, ProductionPattern, int, Supplier, long, long, long, UUID)} for the rest.
     *
     * @param promisedToRequest result items the backing request is waiting for from this order. It is normally
     *                          <b>less</b> than the whole run yields, because a pattern makes whole runs and the
     *                          surplus was asked for by nobody ({@link #promisedToRequest()})
     */
    public static <K, L> ProductionOrder<K, L> start(UUID id, L station, ProductionPattern<K> pattern, int runs,
            Supplier<UUID> lineIds, long now, long timeoutTicks, long resultStockNow, @Nullable UUID backingRequest,
            long promisedToRequest) {
        return start(id, station, pattern, runs, lineIds, now, timeoutTicks, resultStockNow, backingRequest,
                promisedToRequest, false, null);
    }

    /**
     * A <b>step of a production plan</b> (M20, issue #4, ADR-032): an ordinary production order whose product another
     * order is waiting for, named by that order's ingredient line {@code parentLine}.
     * <p>
     * Nothing about the crane, the station or the timeout is special here — the crane brings the ingredients, the
     * player's machine works, and the product comes back through a warehouse input into the racks, where the parent's
     * own {@code SUPPLY} job then fetches it. Wareworks still crafts nothing and there is no machine-to-machine
     * shortcut (ADR-024).
     * <p>
     * Two things do differ, and both are the safety property of a chain:
     * <ul>
     * <li>nobody is waiting for a step directly, so it has no backing request and promises nothing to one;</li>
     * <li>a step is completed <b>only</b> by items the warehouse really stored out of one of its own inputs
     * ({@link #withStored}) and never by a rise of the result's stock level ({@link #countsStockLevels()}), because its
     * completion is what hands the <i>parent's</i> ingredients to the next machine. A second plank farm must not
     * complete a step whose sawmill swallowed the batch — the same argument M15 made one level up (ADR-026,
     * ADR-032).</li>
     * </ul>
     * It therefore keeps no stock baseline at all, exactly like {@link #restock}.
     *
     * @param parentLine the ingredient line of the parent order this step's product is for
     */
    public static <K, L> ProductionOrder<K, L> step(UUID id, L station, ProductionPattern<K> pattern, int runs,
            Supplier<UUID> lineIds, long now, long timeoutTicks, UUID parentLine) {
        return start(id, station, pattern, runs, lineIds, now, timeoutTicks, 0L, null, 0L, false,
                Objects.requireNonNull(parentLine, "parentLine"));
    }

    /**
     * An <b>automatic restock order</b> (M15 part 2, issue #3): the warehouse itself refilling a stock rule's minimum,
     * so there is no request behind it and nothing to give back if it fails. Everything else about it — the supply
     * lines, the crane jobs, the timeout — is an ordinary production order.
     * <p>
     * The one difference is <b>how its result is counted</b>: an automatic order is completed only by items the
     * warehouse really stored out of one of its inputs ({@link #withStored}) and never by a rise of the result's stock
     * level, because its completion is what decides whether the safety stop fires ({@link #countsStockLevels()}). It
     * therefore keeps no stock baseline at all. A fluid-result pattern makes an automatic <b>fluid</b> order (issue #83,
     * ADR-097), completed only by fluid a crane collected out of a Fluid Intake.
     */
    public static <K, L> ProductionOrder<K, L> restock(UUID id, L station, ProductionPattern<K> pattern, int runs,
            Supplier<UUID> lineIds, long now, long timeoutTicks) {
        return start(id, station, pattern, runs, lineIds, now, timeoutTicks, 0L, null, 0L, true, null);
    }

    /**
     * A new order for {@code runs} runs of {@code pattern}, delivering the concrete {@code lines} a plan chose
     * (ADR-082): one {@link SupplyLine} per {@link NodeLine}, each with a fresh id and the filter that chose it. This is
     * how every order of a pattern with choices is created; the order never refers back to its pattern afterwards.
     * See {@link #start(UUID, Object, ProductionPattern, int, Supplier, long, long, long, UUID, long)} for the rest.
     */
    public static <K, L> ProductionOrder<K, L> start(UUID id, L station, ProductionPattern<K> pattern, int runs,
            List<NodeLine<K>> lines, Supplier<UUID> lineIds, long now, long timeoutTicks, long resultStockNow,
            @Nullable UUID backingRequest, long promisedToRequest) {
        return build(id, station, pattern, runs, Objects.requireNonNull(lines, "lines"), lineIds, now, timeoutTicks,
                resultStockNow, backingRequest, promisedToRequest, false, null);
    }

    /** {@link #step(UUID, Object, ProductionPattern, int, Supplier, long, long, UUID)} with the plan's concrete lines. */
    public static <K, L> ProductionOrder<K, L> step(UUID id, L station, ProductionPattern<K> pattern, int runs,
            List<NodeLine<K>> lines, Supplier<UUID> lineIds, long now, long timeoutTicks, UUID parentLine) {
        return build(id, station, pattern, runs, Objects.requireNonNull(lines, "lines"), lineIds, now, timeoutTicks,
                0L, null, 0L, false, Objects.requireNonNull(parentLine, "parentLine"));
    }

    /** {@link #restock(UUID, Object, ProductionPattern, int, Supplier, long, long)} with concrete lines. */
    public static <K, L> ProductionOrder<K, L> restock(UUID id, L station, ProductionPattern<K> pattern, int runs,
            List<NodeLine<K>> lines, Supplier<UUID> lineIds, long now, long timeoutTicks) {
        return build(id, station, pattern, runs, Objects.requireNonNull(lines, "lines"), lineIds, now, timeoutTicks,
                0L, null, 0L, true, null);
    }

    private static <K, L> ProductionOrder<K, L> start(UUID id, L station, ProductionPattern<K> pattern, int runs,
            Supplier<UUID> lineIds, long now, long timeoutTicks, long resultStockNow, @Nullable UUID backingRequest,
            long promisedToRequest, boolean restock, @Nullable UUID parentLine) {
        Objects.requireNonNull(pattern, "pattern");
        // A choice is a filter no rack holds; an order of it must be built from the keys a plan chose (ADR-082, D11).
        if (pattern.hasChoices())
            throw new IllegalArgumentException("a pattern with choices needs planned lines: " + pattern.made());
        // A fluid cell is delivered as filled containers a plan chose (issue #55): an order built from the ingredients
        // alone would forget the fluid, and the machine would never get it.
        if (pattern.hasFluids())
            throw new IllegalArgumentException("a pattern with fluid cells needs planned lines: " + pattern.made());
        return build(id, station, pattern, runs, null, lineIds, now, timeoutTicks, resultStockNow, backingRequest,
                promisedToRequest, restock, parentLine);
    }

    private static <K, L> ProductionOrder<K, L> build(UUID id, L station, ProductionPattern<K> pattern, int runs,
            @Nullable List<NodeLine<K>> planned, Supplier<UUID> lineIds, long now, long timeoutTicks,
            long resultStockNow, @Nullable UUID backingRequest, long promisedToRequest, boolean restock,
            @Nullable UUID parentLine) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(lineIds, "lineIds");
        if (runs < 1)
            throw new IllegalArgumentException("runs must be at least 1: " + runs);
        List<SupplyLine<K>> lines;
        if (planned == null) {
            lines = new ArrayList<>(pattern.ingredients().size());
            for (ProductionEntry<K> ingredient : pattern.ingredients())
                lines.add(SupplyLine.of(Objects.requireNonNull(lineIds.get(), "line id"), ingredient.key(),
                        ingredient.totalFor(runs)));
        } else {
            lines = new ArrayList<>(planned.size());
            for (NodeLine<K> line : planned)
                lines.add(new SupplyLine<>(Objects.requireNonNull(lineIds.get(), "line id"), line.key(),
                        (int) Math.min(Integer.MAX_VALUE, line.amount()), 0, line.choice(), line.fluid(),
                        line.route()));
        }
        // A fluid pattern makes a fluid order (issue #82): no item result, the fluid in millibuckets. It keeps the
        // restock flag (issue #83, ADR-097); the canonical constructor clears only the selector binding.
        return new ProductionOrder<K, L>(id, station, pattern.itemResult().map(ProductionEntry::key).orElse(null),
                pattern.resultFor(runs), lines, ProductionOrderState.WAITING_FOR_INGREDIENTS,
                deadline(now, timeoutTicks), 0L, Math.max(0L, resultStockNow), Optional.ofNullable(backingRequest),
                promisedToRequest, restock, Optional.ofNullable(parentLine), Optional.empty(), 0,
                pattern.fluidResult().map(FluidCell::fluid));
    }

    /** Whether the order still promises ingredients and can still finish. */
    public boolean isOpen() {
        return state.isOpen();
    }

    /**
     * Whether the warehouse started this order by itself to refill a stock rule ({@link #restock()}). It is the one
     * kind of order that can trip a rule's safety stop, and the one nobody is waiting for. Since issue #83 (ADR-097)
     * a fluid order may be one too, so a restock order's result is asked through {@link #made()}, never
     * {@link #result()}.
     */
    public boolean isRestock() {
        return restock;
    }

    /**
     * Whether this order is a <b>step of a production plan</b>: another order's ingredient line is waiting for its
     * product ({@link #parentLine()}, M20, ADR-032). A step that loses its parent simply stops being one
     * ({@link #withoutParentLine()}) and runs on as an ordinary order.
     */
    public boolean isStep() {
        return parentLine.isPresent();
    }

    /**
     * Whether a rise of the result's <b>stock level</b> may complete this order ({@link #withResultStock}).
     * <p>
     * It may for an order a player or a redstone request asked for: somebody is waiting, and an item that turns up
     * from anywhere satisfies them just as well (§3.5.3). It may <b>not</b> for an automatic order (M15 part 2), and
     * that is the whole of the safety stop: completion is what decides whether a rule keeps ordering, and a level
     * rise says nothing about <i>where</i> the items came from. An unrelated farm, a barrel tipped into a rack, or a
     * player taking the product out and putting it back would otherwise complete an order whose ingredients a machine
     * had swallowed — and the rule would go on feeding that machine for ever. An automatic order is therefore counted
     * only by {@link #withStored}.
     * <p>
     * It may not for a <b>step of a plan</b> either (M20, {@link #isStep()}), for the same reason one level down: the
     * completion of a step is what hands the <i>parent's</i> ingredients to the next machine, so a level rise from an
     * unrelated source would set a whole chain going on the strength of items no machine of this plan made. A
     * <b>root</b> keeps the channel: somebody is waiting for the root, and an item that turns up from anywhere
     * satisfies them just as well (§3.5.3).
     * <p>
     * A <b>fluid order</b> never does (issue #82, ADR-096): a bay's level also rises by a pipe into its back face or a
     * reclaimed output, so only fluid a crane collected out of a Fluid Intake counts
     * ({@link ProductionOrders#observeStoredFluid}).
     */
    public boolean countsStockLevels() {
        return !restock && !isStep() && !selectorBound() && !makesFluid();
    }

    /**
     * Whether this order was created at a Recipe Selector station (ADR-085). Its completion opens the station's line
     * for another result, so only arrivals out of its own return input may complete it
     * ({@link #selectorReturn()}, {@link ProductionOrders#observeStored}); a rise of the stock level never does
     * ({@link #countsStockLevels()}), and like a step it counts arrivals only after it has handed something over.
     */
    public boolean selectorBound() {
        return selectorRuns > 0;
    }

    /**
     * This order bound to a Recipe Selector station: {@code runs} runs to wait for and the station's return input
     * {@code returnInput} ({@code null} while the station has none). {@code runs} below 1 unbinds it.
     * <p>
     * <b>Unbinding resets the stock baseline to {@link #BASELINE_PENDING}</b>, as {@link #withoutParentLine()} does: a
     * bound order never kept one ({@link #countsStockLevels()} was false, so {@link #resultStockSeen()} is still the
     * level at its creation), and an order that gains the stock-level channel with that old baseline would count every
     * rise since then, including items other selector orders were already credited with, as its own product.
     */
    public ProductionOrder<K, L> withSelector(@Nullable L returnInput, int runs) {
        // A fluid order is never selector-bound (issue #82, P1a): returned unchanged rather than thrown at, so a
        // station whose selector was switched on does not fail a tick over an order it cannot bind.
        if (makesFluid())
            return this;
        long baseline = runs < 1 && selectorBound() ? BASELINE_PENDING : resultStockSeen;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, deadlineTick, produced,
                baseline, backingRequest, promisedToRequest, restock, parentLine,
                Optional.ofNullable(returnInput), runs, resultFluid);
    }

    /**
     * This selector order with {@code returnInput} as its return input: the station had none when the order was
     * created, or the player bound another before the order handed anything over (the caller checks that). An order
     * that is not selector-bound is returned unchanged.
     */
    public ProductionOrder<K, L> withSelectorReturn(L returnInput) {
        Objects.requireNonNull(returnInput, "returnInput");
        if (makesFluid() || !selectorBound() || selectorReturn.filter(returnInput::equals).isPresent())
            return this;
        return withSelector(returnInput, selectorRuns);
    }

    /**
     * Whether this order has <b>something in its line</b> (ADR-085): its machine may be at work
     * ({@link #machineMayWork()}), or the order got past waiting for its ingredients. An engaged order's ingredients may be in the
     * station, its Packager, a box on the way or the machine, which is why a Recipe Selector never switches the line to
     * another result while one is open, and why cancelling one trims it instead of ending it
     * ({@link #trimmedToDelivered}). A finished order is engaged only if something was delivered.
     */
    public boolean engaged() {
        return machineMayWork() || (isOpen() && state != ProductionOrderState.WAITING_FOR_INGREDIENTS);
    }

    /**
     * Whether the machine behind the station may have begun on this order (issue #72): a crane trip handed something
     * over, or what is there pays for some of the result without one. The second half only ever holds for an order whose
     * ingredients are all fluids that already stood in the station's compartment ({@link SupplyLine#credited()}); for any
     * other order such residue alone starts nothing, because no item has reached the machine.
     */
    public boolean machineMayWork() {
        return handedOver() || PackageModeDrain.makeable(this) > 0L;
    }

    /** Whether a crane trip has handed anything over for this order ({@link SupplyLine#handedOver()}). */
    public boolean handedOver() {
        for (SupplyLine<K> line : lines) {
            if (line.handedOver() > 0)
                return true;
        }
        return false;
    }

    /**
     * The ingredients the screens show as being at the machine: for an open order {@link #deliveredIngredients()}, poured
     * fluid included, and 0 exactly while its machine cannot have begun ({@link #machineMayWork()}), which is what
     * decides whether a failing plan ends it. For a finished order it is {@link #lostIngredients()}, items only.
     */
    public int ingredientsAtMachine() {
        if (!isOpen())
            return lostIngredients();
        return machineMayWork() ? deliveredIngredients() : 0;
    }

    /**
     * Whether an arrival may be counted towards this order at all ({@link #withStored}): it must be open, and an
     * automatic order must have been given something first.
     * <p>
     * The gate is the mirror image of {@link #endedWithLostIngredients()}. A machine cannot have made anything before
     * the crane dropped an ingredient at it ({@link #machineMayWork()}, which also knows the one exception: fluid that
     * already stood in the station's tank), so an automatic order with nothing handed over can only be completed by
     * somebody else's items — and it is exactly the order that has delivered nothing which must be allowed to time out
     * without pausing anything.
     * <p>
     * The gate is phrased over {@link #countsStockLevels()} rather than over {@link #restock()} so that it covers a
     * <b>step</b> too (M20): a step is the other kind of order that has no second channel, and one that has been given
     * nothing yet could otherwise be completed by somebody else's batch — which would hand its parent's ingredients to
     * the next machine on no evidence at all.
     */
    public boolean countsArrivals() {
        return isOpen() && (countsStockLevels() || machineMayWork());
    }

    /**
     * Whether this order ended <b>badly</b>: it is finished, it did not complete, and the crane had already dropped
     * ingredients at the production station. Those items are gone ({@code docs/warehouse-system.md} §3.5.4), and for
     * an automatic order this is exactly the safety stop's condition (M15 part 2).
     * <p>
     * An order that gave up while the crane was still fetching answers {@code false}: nothing left the warehouse, so
     * there is nothing to protect a player from.
     * <p>
     * For an automatic order, {@link ProductionOrderState#COMPLETE} really is evidence that the machine gave something
     * back, because such an order is only ever completed by items the warehouse stored out of one of its inputs
     * ({@link #countsStockLevels()}). The one thing that remains indistinguishable is a <i>second</i> source of the
     * same product feeding the same warehouse through an input: the warehouse did receive the items, and no
     * bookkeeping can say which machine made them ({@code docs/warehouse-system.md} §3.6.3, ADR-026).
     */
    public boolean endedWithLostIngredients() {
        return state.isFinished() && state != ProductionOrderState.COMPLETE && lostIngredients() > 0;
    }

    /**
     * The handed-over ingredients an order that ended badly leaves behind for good: the items the crane dropped at the
     * production station. A <b>tank line</b> counts nothing (issue #70, ADR-093 D7): its fluid stays in the station's
     * compartment, where the next order of that fluid is credited with it, and a line credited with such residue when
     * it was created had nothing handed over at all. So an order with only fluid at its station never trips the safety
     * stop, and the count it reports is items, never millibuckets.
     */
    public int lostIngredients() {
        int total = 0;
        for (SupplyLine<K> line : lines) {
            if (!line.isTank())
                total += line.delivered();
        }
        return total;
    }

    /** The ingredient line with {@code lineId}, if this order has it. */
    public Optional<SupplyLine<K>> line(UUID lineId) {
        Objects.requireNonNull(lineId, "lineId");
        for (SupplyLine<K> line : lines) {
            if (line.id().equals(lineId))
                return Optional.of(line);
        }
        return Optional.empty();
    }

    /**
     * Items of {@code key} this order still has to take out of storage. 0 for a finished order, because a finished
     * order promises nothing any more — which is exactly what releases its reservations
     * ({@code WarehouseControllerBlockEntity#availableStock}).
     */
    public int outstanding(K key) {
        Objects.requireNonNull(key, "key");
        if (!isOpen())
            return 0;
        int total = 0;
        for (SupplyLine<K> line : lines) {
            if (!line.isFluid() && line.key().equals(key))
                total += line.remaining();
        }
        return total;
    }

    /**
     * Items over all ingredients this order still has to fetch; a tank line counts its millibuckets as whole buckets,
     * rounded up ({@link #ingredientUnits}).
     */
    public int outstandingIngredients() {
        if (!isOpen())
            return 0;
        int total = 0;
        for (SupplyLine<K> line : lines)
            total += ingredientUnits(line, line.remaining());
        return total;
    }

    /**
     * {@code amount} of {@code line} as ingredient units: items, or for a tank line, whose amounts are millibuckets
     * (issue #70), whole buckets rounded up, as ADR-093 D10 counts them, so a sum over the lines never adds millibuckets
     * to items.
     */
    static int ingredientUnits(SupplyLine<?> line, int amount) {
        if (!line.isTank() || amount <= 0)
            return amount;
        return (int) ((amount + (long) FluidCell.BUCKET_MB - 1L) / FluidCell.BUCKET_MB);
    }

    /**
     * Ingredients already at the production station, over all lines: what the crane dropped there, and fluid a tank line
     * was credited with because it already stood in the station's compartment ({@link SupplyLine#credited()}). Whether
     * the order has begun is {@link #machineMayWork()}, never this number (issue #72).
     * <p>
     * This is the number the "cannot be undone" boundary is about ({@code docs/warehouse-system.md} §3.5): a cancelled
     * or timed-out order with a positive count left those items at the machine, and nothing takes them back out of it.
     * It answers for a finished order too, which is exactly when it is asked.
     */
    public int deliveredIngredients() {
        int total = 0;
        for (SupplyLine<K> line : lines)
            total += ingredientUnits(line, line.delivered());
        return total;
    }

    /** Result items this order still waits for; 0 once it has seen enough or ended. */
    public long outstandingResult() {
        return isOpen() ? unproducedAmount() : 0L;
    }

    /**
     * Result items this order never saw arrive, <b>whatever its state</b>. Unlike {@link #outstandingResult()} this
     * also answers for a finished order, which is what a cancelled or timed-out order's backing request has to be
     * given back ({@code WarehouseControllerBlockEntity}): those items are never coming.
     */
    public long unproducedAmount() {
        return Math.max(0L, resultAmount - produced);
    }

    /**
     * Result items this order <b>promised its backing request</b> and never delivered: what that request has to be
     * given back when the order ends without producing everything ({@code WarehouseControllerBlockEntity}).
     * <p>
     * This is deliberately not {@link #unproducedAmount()}. A pattern makes whole runs, so {@link #resultAmount()} is
     * regularly larger than what the request asked production for; giving the request the whole shortfall back would
     * take items off it that production never owed it — items the aisle may well have in stock
     * ({@code docs/warehouse-system.md} §3.5.3, §3.5.4). 0 for an order nobody is waiting on.
     */
    public long unfulfilledPromise() {
        return Math.max(0L, promisedToRequest - produced);
    }

    /** This order with another deadline (a world reload gives every restored order its full timeout again). */
    public ProductionOrder<K, L> withDeadline(long newDeadline) {
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, newDeadline, produced,
                resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn, selectorRuns,
                resultFluid);
    }

    /**
     * This order after a machine made visible progress on it without any count changing — a Warehouse Crafter Feeder
     * laid a batch of its ingredients into a Crafter or saw a run crafted (issue #34, ADR-067): an open order's deadline
     * moves out to {@code timeoutTicks} after {@code now}, and never earlier than it already was. A finished order is
     * returned unchanged, because its deadline is the moment it ended.
     */
    public ProductionOrder<K, L> withProgress(long now, long timeoutTicks) {
        if (!isOpen())
            return this;
        long next = Math.max(deadlineTick, deadline(now, timeoutTicks));
        return next == deadlineTick ? this : withDeadline(next);
    }

    /** Whether every ingredient line has been served completely. */
    public boolean allIngredientsDelivered() {
        for (SupplyLine<K> line : lines) {
            if (!line.isComplete())
                return false;
        }
        return true;
    }

    /**
     * This order with {@code amount} more items delivered on line {@code lineId}. An unknown line or a delivery of 0
     * changes nothing. Once every line is complete the state becomes {@link ProductionOrderState#DELIVERED}; any
     * delivery pushes the deadline out.
     * <p>
     * A <b>finished</b> order still counts the delivery, but neither its state nor its deadline moves. A crane that
     * was already carrying ingredients when the order was cancelled really does drop them at the station, and
     * {@link #deliveredIngredients()} is the number the screen prints as "not recovered" — leaving such a drop
     * uncounted would understate the loss by exactly the amount that was in flight
     * ({@code docs/warehouse-system.md} §3.5.4).
     */
    public ProductionOrder<K, L> withDelivered(UUID lineId, int amount, long now, long timeoutTicks) {
        return withLine(lineId, amount, line -> line.withDelivered(amount), now, timeoutTicks);
    }

    /**
     * This order with {@code amount} millibuckets on tank line {@code lineId} that already stood in its station's
     * compartment (issue #72): delivered, as with {@link #withDelivered}, but handed over by no trip, so on its own it
     * does not begin the order ({@link #machineMayWork()}).
     */
    public ProductionOrder<K, L> withCredited(UUID lineId, int amount, long now, long timeoutTicks) {
        return withLine(lineId, amount, line -> line.withCredited(amount), now, timeoutTicks);
    }

    private ProductionOrder<K, L> withLine(UUID lineId, int amount, UnaryOperator<SupplyLine<K>> change, long now,
            long timeoutTicks) {
        Objects.requireNonNull(lineId, "lineId");
        if (amount <= 0)
            return this;
        List<SupplyLine<K>> updated = new ArrayList<>(lines.size());
        boolean changed = false;
        for (SupplyLine<K> line : lines) {
            SupplyLine<K> next = line.id().equals(lineId) ? change.apply(line) : line;
            changed |= next != line;
            updated.add(next);
        }
        if (!changed)
            return this;
        if (!isOpen())
            return new ProductionOrder<K, L>(id, station, result, resultAmount, updated, state, deadlineTick, produced,
                    resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn,
                    selectorRuns, resultFluid);
        boolean complete = true;
        for (SupplyLine<K> line : updated)
            complete &= line.isComplete();
        return new ProductionOrder<K, L>(id, station, result, resultAmount, updated,
                complete ? ProductionOrderState.DELIVERED : state, deadline(now, timeoutTicks), produced,
                resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn, selectorRuns,
                resultFluid);
    }

    /**
     * The production station's buffer no longer holds this order's ingredients, so the player's machine took them:
     * {@link ProductionOrderState#DELIVERED} becomes {@link ProductionOrderState#WAITING_FOR_RESULT}. Any other state
     * is unchanged.
     */
    public ProductionOrder<K, L> withIngredientsTaken(long now, long timeoutTicks) {
        if (state != ProductionOrderState.DELIVERED)
            return this;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines,
                ProductionOrderState.WAITING_FOR_RESULT,
                deadline(now, timeoutTicks), produced, resultStockSeen, backingRequest, promisedToRequest, restock,
                parentLine, selectorReturn, selectorRuns, resultFluid);
    }

    /**
     * This order after observing the result's current stock level.
     * <p>
     * Only <b>increases</b> count: the level also falls when the crane serves a request out of the same stock, and a
     * falling level says nothing about production. The order completes once it has seen {@link #resultAmount()} items
     * arrive — from any source, which is deliberate for an order somebody is waiting for: a player who puts the product
     * in by hand has satisfied the request just as well.
     * <p>
     * An <b>automatic</b> order is not counted here at all ({@link #countsStockLevels()}); {@link #withStored} is its
     * only channel.
     */
    public ProductionOrder<K, L> withResultStock(long stockNow, long now, long timeoutTicks) {
        return withResultStock(stockNow, observableGain(stockNow), now, timeoutTicks);
    }

    /**
     * This order after {@code amount} result items really arrived in the warehouse: the crane stored them out of one of
     * the aisle's own warehouse inputs, which is the route the product of a pattern takes back into the racks
     * ({@code docs/warehouse-system.md} §3.5).
     * <p>
     * Unlike {@link #withResultStock} this counts an <b>event</b> and not a level, so it needs no baseline and cannot be
     * fooled by the level falling and rising again. It is what an automatic order is completed by, and for such an
     * order nothing is counted before the crane has dropped an ingredient at the machine ({@link #countsArrivals()}).
     * An arrival of 0, a closed order and an order that already has everything it waits for all change nothing.
     */
    public ProductionOrder<K, L> withStored(long amount, long now, long timeoutTicks) {
        if (amount <= 0L || !countsArrivals())
            return this;
        long counted = Math.min(amount, outstandingResult());
        if (counted <= 0L)
            return this;
        long total = saturatedAdd(produced, counted);
        boolean complete = total >= resultAmount;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines,
                complete ? ProductionOrderState.COMPLETE : state, complete ? now : deadline(now, timeoutTicks), total,
                resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn, selectorRuns,
                resultFluid);
    }

    /**
     * Result items this order could count from a stock level of {@code stockNow}: the increase over the level it last
     * saw. 0 for a finished order and for a level that did not rise.
     * <p>
     * 0 as well while the baseline is {@link #BASELINE_PENDING}: the next observation adopts the level that is there
     * and counting starts from it.
     * <p>
     * It is separate from {@link #withResultStock(long, long, long, long)} because one arrival must be credited
     * <b>once</b>: with two open orders for the same result, each would otherwise count the same items in full and
     * both would complete although only one batch was made ({@link ProductionOrders#observeResult}). An automatic order
     * answers 0 whatever the level is ({@link #countsStockLevels()}).
     */
    public long observableGain(long stockNow) {
        return isOpen() && countsStockLevels() ? Math.max(0L, Math.max(0L, stockNow) - resultStockSeen) : 0L;
    }

    /**
     * {@link #withResultStock(long, long, long)} with the part of the increase that belongs to <b>this</b> order:
     * {@code gained} is counted as produced (never more than it still waits for), and the level is remembered as the
     * new baseline either way, so the same arrival is not seen again on the next observation.
     */
    public ProductionOrder<K, L> withResultStock(long stockNow, long gained, long now, long timeoutTicks) {
        if (!isOpen() || !countsStockLevels())
            return this;
        long current = Math.max(0L, stockNow);
        long counted = Math.max(0L, Math.min(gained, outstandingResult()));
        if (counted == 0L && current == resultStockSeen)
            return this;
        long total = saturatedAdd(produced, counted);
        boolean complete = total >= resultAmount;
        // A finished order's deadline is the moment it ended, so the controller can forget it a fixed time later
        // (ProductionOrders#prune); an open one's deadline is pushed out by every arrival it really counted — an
        // arrival that went to another order is no progress of this one and must not extend its timeout.
        long nextDeadline = complete ? now : counted > 0L ? deadline(now, timeoutTicks) : deadlineTick;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines,
                complete ? ProductionOrderState.COMPLETE : state, nextDeadline, total, current, backingRequest,
                promisedToRequest, restock, parentLine, selectorReturn, selectorRuns, resultFluid);
    }

    /**
     * This order as timed out, if it is open and {@code now} has reached its deadline; unchanged otherwise. A timed-out
     * order stops promising ingredients, and the ones a machine already took are not recovered
     * ({@link ProductionOrderState#handedIngredientsOver()}).
     */
    public ProductionOrder<K, L> timedOutAt(long now) {
        if (!isOpen() || now < deadlineTick)
            return this;
        return endedAt(ProductionOrderState.TIMED_OUT, now);
    }

    /** This order as cancelled at {@code now}; a finished order is unchanged. */
    public ProductionOrder<K, L> cancelled(long now) {
        return isOpen() ? endedAt(ProductionOrderState.CANCELLED, now) : this;
    }

    /**
     * This selector order cut down to what it has already handed over (ADR-085, design §5.5): how a cancel or a failed
     * plan ends an {@linkplain #engaged() engaged} selector order without opening its station's line for another
     * result while its ingredients are still in it.
     * <p>
     * The order keeps the <b>whole runs</b> its deliveries pay for, {@code fullRuns = min over lines of
     * floor(delivered * selectorRuns / required)}: every line's {@code required} becomes what it delivered (nothing more
     * is fetched), {@link #resultAmount()} and {@link #selectorRuns()} shrink to those runs (a pattern's yield is linear,
     * {@link ProductionPattern#resultFor}), and the deadline starts over ({@code timeoutTicks} from {@code now}, never
     * earlier than it already was). An order whose lines are now all served moves
     * on to {@link ProductionOrderState#DELIVERED}; one that has already counted that many results is
     * {@link ProductionOrderState#COMPLETE} at once. Whatever the deliveries hold beyond those runs is a partial run the
     * machine cannot finish: it stays where it is and is the player's to see (a busy machine, a refused box), never a
     * product counted for anybody.
     * <p>
     * When not even one whole run was handed over, nothing whole can ever come back, and an order with nothing to wait
     * for cannot exist ({@code resultAmount >= 1}): the order is then <b>cancelled</b> exactly as any other, which ends it
     * with lost ingredients and lets the controller stop the station visibly (design I5). An order that is finished or
     * not selector-bound is returned unchanged.
     */
    public ProductionOrder<K, L> trimmedToDelivered(long now, long timeoutTicks) {
        if (!isOpen() || !selectorBound())
            return this;
        long fullRuns = selectorRuns;
        for (SupplyLine<K> line : lines)
            fullRuns = Math.min(fullRuns, (long) line.delivered() * selectorRuns / line.required());
        if (fullRuns <= 0L)
            return cancelled(now);
        List<SupplyLine<K>> trimmed = new ArrayList<>(lines.size());
        for (SupplyLine<K> line : lines) {
            // fullRuns > 0 means every line delivered something, so required stays at least 1.
            trimmed.add(line.isComplete() ? line
                    : new SupplyLine<>(line.id(), line.key(), line.delivered(), line.delivered(), line.choice(),
                            line.fluid(), line.route(), line.credited()));
        }
        int runs = (int) fullRuns;
        int amount = (int) Math.max(1L, Math.min(resultAmount, (long) resultAmount * runs / selectorRuns));
        boolean complete = produced >= amount;
        ProductionOrderState next = complete ? ProductionOrderState.COMPLETE
                : state == ProductionOrderState.WAITING_FOR_INGREDIENTS ? ProductionOrderState.DELIVERED
                : state;
        return new ProductionOrder<K, L>(id, station, result, amount, trimmed, next,
                complete ? now : Math.max(deadlineTick, deadline(now, timeoutTicks)), produced, resultStockSeen,
                backingRequest, promisedToRequest, restock, parentLine, selectorReturn, runs, resultFluid);
    }

    /**
     * The same order under another name for the <b>same</b> production station (M21, ADR-033): the warehouse was
     * rebuilt and the station's rack position is called something else now.
     * <p>
     * Nothing else about the order changes — not its ingredients, not what was already delivered, not its deadline and
     * not its place in a plan — because nothing about it did: a remap renames labels, it never moves a machine or an
     * item. An order whose station really is gone is cancelled instead, never re-pointed.
     */
    public ProductionOrder<K, L> atStation(L newStation) {
        Objects.requireNonNull(newStation, "newStation");
        if (newStation.equals(station))
            return this;
        return new ProductionOrder<K, L>(id, newStation, result, resultAmount, lines, state, deadlineTick, produced,
                resultStockSeen, backingRequest, promisedToRequest, restock, parentLine, selectorReturn, selectorRuns,
                resultFluid);
    }

    /**
     * This order without its backing request (the request was served, cancelled or lost). The promise goes with it:
     * there is nobody left to give anything back to, so the order simply runs on and its result lands in stock.
     */
    public ProductionOrder<K, L> withoutBackingRequest() {
        if (backingRequest.isEmpty())
            return this;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, deadlineTick, produced,
                resultStockSeen, Optional.empty(), 0L, restock, parentLine, selectorReturn, selectorRuns, resultFluid);
    }

    /**
     * This order backed by {@code backing} instead of its current backing id, everything else unchanged (issue #84,
     * ADR-098). Only for rebinding an order that already has a backing id: a Fluid Output renews its demand id
     * (a stock tank taken out or put back) while it keeps its pending fluid, and the orders made for that demand
     * follow it. A restock order is never rebound: the compact constructor would clear its flag.
     */
    public ProductionOrder<K, L> withBackingRequest(UUID backing) {
        Objects.requireNonNull(backing, "backing");
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, deadlineTick, produced,
                resultStockSeen, Optional.of(backing), promisedToRequest, restock, parentLine, selectorReturn,
                selectorRuns, resultFluid);
    }

    /**
     * This order promising its backing request up to {@code amount} fewer of the items it has not made yet (issue #24
     * review fix): an asker of a merged request gave its own share back, and the part of that share production was to
     * make goes with it. Only the unfulfilled part is lowered — what was already made stays counted — and the backing
     * request stays, so the order still answers for whatever it promises to whoever is left.
     */
    public ProductionOrder<K, L> withPromiseReducedBy(long amount) {
        long take = Math.min(Math.max(0L, amount), unfulfilledPromise());
        if (take == 0L)
            return this;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, deadlineTick, produced,
                resultStockSeen, backingRequest, promisedToRequest - take, restock, parentLine, selectorReturn,
                selectorRuns, resultFluid);
    }

    /**
     * This order without its parent line: it stops being a step of a plan and runs on as an ordinary order, so its
     * product simply lands in stock as items nobody promised (M20, ADR-032). The exact analogue of
     * {@link #withoutBackingRequest()}, and the only way a parent link is ever cleared.
     * <p>
     * It is what happens to a step whose parent is gone or can no longer use what it makes — a plan broken by a
     * truncated save ({@link ProductionOrders#validatePlans}), a parent that ended, or a player who put the
     * intermediate into a rack by hand so the parent's line no longer needs anything. <b>Detaching is deliberately
     * kinder than cancelling</b> whenever the crane has already dropped ingredients at the machine: those items are in
     * the machine and nothing takes them back out, so letting the step finish turns them into a product the player
     * keeps instead of a loss ({@code docs/warehouse-system.md} §3.5.4). A detached step keeps the arrival channel, so
     * a machine that swallowed <i>its</i> batch is still caught.
     * <p>
     * <b>The stock baseline is reset to {@link #BASELINE_PENDING}</b>, because a step never kept one
     * ({@link #countsStockLevels()} was false for it, so {@link #resultStockSeen()} stayed 0). Without that, the order
     * would gain the stock-level channel with a baseline of zero and the <i>whole</i> stock of its result would count
     * as its own progress on the very next observation — an order completed by items nobody made. The next observation
     * adopts the level that is really there and the channel counts from then on.
     */
    public ProductionOrder<K, L> withoutParentLine() {
        if (parentLine.isEmpty())
            return this;
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, state, deadlineTick, produced,
                BASELINE_PENDING, backingRequest, promisedToRequest, restock, Optional.empty(), selectorReturn,
                selectorRuns, resultFluid);
    }

    /**
     * This order in a finished state, with its deadline set to the moment it ended. A finished order's deadline is no
     * longer a timeout but the timestamp {@link ProductionOrders#prune} forgets it from.
     */
    private ProductionOrder<K, L> endedAt(ProductionOrderState next, long now) {
        return new ProductionOrder<K, L>(id, station, result, resultAmount, lines, next, now, produced, resultStockSeen,
                backingRequest, promisedToRequest, restock, parentLine, selectorReturn, selectorRuns, resultFluid);
    }

    /** The deadline {@code timeoutTicks} after {@code now}, saturating instead of overflowing. */
    private static long deadline(long now, long timeoutTicks) {
        return saturatedAdd(now, Math.max(1L, timeoutTicks));
    }

    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }
}
