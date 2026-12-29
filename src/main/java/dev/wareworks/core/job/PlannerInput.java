package dev.wareworks.core.job;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongBiFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.inventory.StockView;
import dev.wareworks.core.warehouse.FluidRoute;

/**
 * Everything {@link JobPlanner#plan} and {@link JobPlanner#planReroute} read: the crane, the aisle's locations, the
 * stock index, the reservations and callbacks into the live inventories. Build it with {@link #builder}.
 * <p>
 * The planner only ranks with index data and estimates; every candidate it wants to use is validated with the
 * {@link JobPlanner.LiveExtract} / {@link JobPlanner.LiveInsert} callbacks (simulated item handler calls in the content
 * layer), falling through to the next candidate when the live result is too low ({@code docs/warehouse-system.md} §5).
 *
 * @param craneBranch          branch (aisle) of the warehouse the crane stands on; {@value
 *                             dev.wareworks.core.address.RackPosition#FIRST_BRANCH} on a warehouse that does not bend
 * @param craneX               crane position along the aisle
 * @param craneY               crane level
 * @param speeds               crane speeds for travel time ranking ({@link CraneSpeeds#STOPPED} ranks by list order)
 * @param travel               what it costs the crane to drive from one rack position to another; the default
 *                             {@link TravelCost#straight} is the formula a single straight aisle always used
 *                             ({@link TravelTimeModel#travelTicks}), so an input built without it is <b>literally</b>
 *                             the input the planner received before M21
 * @param transferTicks        duration of one pick or drop, for {@link PlannedJob#estimatedTicks()}
 * @param carryLimit           items of a key one trip carries ({@code CapacityMath.carryLimit})
 * @param itemType             the item type of a key (for Minecraft items: the item without its components); for a new
 *                             key, a storage location holding only keys of the same type ranks like an empty one
 * @param stock                stock index; locations holding a key and consolidation ranking
 * @param reservations         the controller's reservations
 * @param requests             open retrieval requests, oldest first
 * @param supplies             ingredients open production orders still owe their production stations, oldest first
 *                             ({@code docs/warehouse-system.md} §3.5, ADR-024). Each is planned as a {@code SUPPLY}
 *                             job exactly like a request is planned as a {@code RETRIEVE}, after the requests and
 *                             before the store round robin
 * @param storageLocations     candidate storage locations in index order (one per inventory: shared-inventory aliases
 *                             excluded)
 * @param inputs               input stations in round-robin order
 * @param outputs              output stations (reroute candidates)
 * @param ports                the aisle's <b>accepting</b> warehouse ports that will take items <b>now</b> (M17, issue
 *                             #12), in a stable index order. The content layer applies the whole policy — the direction,
 *                             the redstone gate, the pulse token and availability — and this list is its answer; the
 *                             planner only ranks what it is given, which is what keeps redstone out of
 *                             {@link JobPlanner}. Every entry is an output station of the aisle, but <b>not</b>
 *                             necessarily an {@code outputs} entry: {@code outputs} holds the output stations a reroute
 *                             may deliver to, and the content layer already keeps accepting ports out of it
 *                             ({@code CraneDispatch#rerouteOutputs}), so in the game the two lists are disjoint. The
 *                             planner does not rely on either shape — {@link JobPlanner#withoutPorts} removes a port
 *                             from {@code outputs} wherever one is passed in both. The default is the empty list: the
 *                             answer of an aisle whose ports all request, which makes the new ranking key answer 0 for
 *                             every pair of candidates and the planner the function it was before M17
 * @param collectSources       the aisle's <b>collecting</b> warehouse ports that will hand items out <b>now</b> (M18,
 *                             issue #13), in a stable index order. As with {@code ports}, the content layer applies the
 *                             whole policy — the direction, the redstone gate, the pulse token, whether the rack and the
 *                             attached inventory are loaded, whether an inventory is there at all, whether it is one this
 *                             aisle already indexes, and whether the cached snapshot holds anything — so this list is its
 *                             answer and {@link JobPlanner} stays free of redstone. Every entry is an output station of
 *                             the aisle and is never an entry of {@code ports}: a port has one direction. The default is
 *                             the empty list, which together with {@link #collectBuffers()} makes an input built without
 *                             them <b>literally</b> the input the planner received before M18
 * @param collectBuffers       the last read snapshot of the inventory behind a collecting port; only called for sources
 *                             the arrival walk really examines. It is the controller's cached snapshot, never a live
 *                             read: the live {@link JobPlanner.LiveExtract} decides the amount and the real pick stays
 *                             authoritative (§3.2.4)
 * @param inputBuffers         the current buffer of an input station; only called for inputs that are examined
 * @param inputCursor          index into the <b>arrival</b> round robin — {@code inputs} followed by
 *                             {@code collectSources} as one virtual list — where the walk starts (taken modulo the
 *                             combined size)
 * @param available            whether a location can be used now (loaded, present, and the crane can drive to it);
 *                             unavailable ones are skipped. The builder wraps what it is given in a
 *                             {@link LocationAvailability}, so the world is asked <b>once per location per pass</b>
 *                             however many item types the pass ranks it for (M22)
 * @param insertEstimate       upper-bound estimate of what a storage location accepts, for pre-filtering
 * @param liveExtract          simulated extraction from a storage location
 * @param liveInsert           simulated insertion into any location
 * @param insertRefused        whether a storage location is known to refuse a key right now (it refused a live
 *                             insertion recently, {@link RefusalMemory}); such locations are skipped without a live call
 * @param extractRefused       whether a storage location is known to give none of a key right now; skipped likewise
 * @param allOrNothing         whether a location takes a carry <b>whole or not at all</b> (M30, issue #21): a fluid
 *                             bay, whose containers are exchanged rather than inserted, cannot keep part of a carry
 *                             because a handling head holds one item key. Consulted only by
 *                             {@link JobPlanner#planReroute}, which has a <b>fixed</b> amount it must place: such a
 *                             location is dropped there unless it takes all of it, and the next candidate is tried.
 *                             The store plan is untouched — it sizes a job by what the location answers, so a bay with
 *                             room for one bucket legitimately gets a job of one bucket. The default is {@code false}
 *                             for every location, which makes the planner the function it was before M30
 * @param roomBound            whether a {@code RETRIEVE} into a target is sized by the target's room <b>when it is
 *                             planned</b> (M27, issue #18, ADR-065): the trip carries at most what the target takes at
 *                             that moment, and it sets off only when the target takes the whole trip or at least one full
 *                             stack ({@code stackSize}) of a larger one; otherwise the request reports
 *                             {@link NoJobReason#OUTPUT_FULL} and waits. The content layer answers {@code true} for
 *                             exactly the warehouse ports, because only there the room never shrinks between the plan
 *                             and the drop while the world runs, so a crane planned that way never waits in front of
 *                             one (the content layer's drop gate takes the leftovers of an older trip back into
 *                             storage instead). Consulted only for
 *                             the target of a retrieve, after {@code available} said it is usable, and never for a
 *                             {@code SUPPLY} or a reroute. The default is {@code false} for every location, the 1-item
 *                             probe the planner made before M27
 * @param stackSize            one full stack of a key, the smallest trip a {@code roomBound} target may be given when the
 *                             request is larger than its room (M27): without it a port drained slowly, by a hopper for
 *                             example, would be served one item at a time, and because requests are planned before
 *                             storing, those trips would starve every input station. The default is {@link Integer#MAX_VALUE}, which
 *                             makes the rule "the whole trip fits or nothing is planned"
 * @param storeFilter          what a storage location's store filter says about a key ({@link FilterMatch}, §3.1):
 *                             {@link FilterMatch#REJECTED} skips the location before the estimate and before any live
 *                             call, {@link FilterMatch#DEDICATED} ranks it above every unfiltered location, and
 *                             {@link FilterMatch#ALLOWED} (a deny list that does not exclude the key) ranks like an
 *                             unfiltered one. Consulted only where items are <b>stored</b> (the store plan and both
 *                             reroutes into storage), never for retrieval; on a {@code RETRIEVE} reroute a rejected
 *                             location is ranked last rather than dropped, so leftovers can go back where they came
 *                             from
 * @param storePriority        the storage priority a player gave a location (M16, issue #11, ADR-028): higher fills
 *                             first and empties last (issue #47, ADR-078). It is a property of the <b>location</b> and
 *                             of nothing else — the type {@code ToIntFunction<? super L>} is that guarantee, and it is
 *                             why a priority can never depend on the item. When <b>storing</b> (the store plan and the
 *                             reroutes into storage) it is the sort key <b>below</b> the store filter, consolidation and
 *                             item-type grouping and <b>above</b> travel time, higher first, so a preference never
 *                             overrules a filter and never mixes item types. When taking <b>out</b> of storage
 *                             (retrieve, supply, and a fill trip's bay and rack) it is the first key, <b>lowest</b>
 *                             first, above travel time. The default is {@link #NO_PRIORITY}, i.e. 0 for every
 *                             location, which makes both rankings the functions they were before M16
 * @param portRank             the signed rank of an accepting warehouse port (M17, issue #12): {@code < 0} an
 *                             <b>overflow</b>, which every storage location outranks, {@code > 0} a <b>diversion</b>,
 *                             which outranks every storage location, and the magnitude minus one is the strength a
 *                             player set, compared like the storage priority. Called only for entries of {@code ports()};
 *                             a rank of 0 means "not an accepting port" and drops the candidate, so a list and a rank
 *                             function that disagree can never export anything. The default is {@link #NO_PORT_RANK}
 * @param storeHeadroom        how many more items of a key the warehouse may still <b>store</b> (M15, issue #3): a
 *                             stock rule's maximum, minus what is stored and on its way in, plus what an open
 *                             production order is still expected to bring back. Consulted once per key in the store
 *                             plan, before the candidate ranking, the estimate and any live call, so a capped item is
 *                             strictly cheaper to refuse than to accept; the default is {@link Long#MAX_VALUE} for
 *                             every key, which is what an aisle without rules answers, so the planner behaves exactly
 *                             as it did before M15. Never consulted by {@link JobPlanner#planReroute}: items already
 *                             in the handling head must always find a target, or the crane holds for ever
 * @param fillSupply           what fill trips can be made of (M31, issue #21, ADR-073): the empty container and fluid of a
 *                             filled key, the bays holding that fluid and their live fill. Consulted only for a
 *                             {@link RequestKind#FILL} request; the default {@link FillSupply#none()} makes an input
 *                             built without it <b>literally</b> the input the planner received before M31
 * @param tankSupply           what pour trips can be made of (issue #70, ADR-093): whether a crane with a fluid tank
 *                             serves this plan, the bays holding a fluid in millibuckets, the room of a station's tank
 *                             compartment and the fluid in flight per line. Consulted only for a fluid line on the
 *                             {@link FluidRoute#TANK} route and for a pour reroute; the default {@link TankSupply#none()}
 *                             makes an input built without it <b>literally</b> the input the planner received before
 *                             issue #70
 * @param relocations          what the warehouse's optimizers asked to move to a better storage location (issue #46,
 *                             ADR-079), oldest order first, at most one need per key. Planned by the <b>last</b> stage of
 *                             {@link JobPlanner#plan}, only when no request, supply or arrival produced a job, so a
 *                             relocation never makes anybody wait. The default is the empty list, which makes an input
 *                             built without it <b>literally</b> the input the planner received before issue #46
 * @param relocateTarget       whether a storage location may receive a relocation of a key at all: the property-of-the-place
 *                             half of the strictly-better rule ({@link RelocationRule}), which the content layer answers
 *                             with "not a fluid bay". Consulted for the relocation stage and the {@code RELOCATE} reroute
 *                             only; the default lets every location through
 * @param storeHeld            whether the items of a key in an input station must <b>stay</b> there (Recipe Selector
 *                             quarantine, ADR-085): a selector station's own return input stores only the products
 *                             that station expects, anything else is left in the input for the player to see. Asked
 *                             once per input and key before anything else of the store plan, so a held key costs no
 *                             estimate and no live call, adds no reason and does not count as work. Inputs only:
 *                             collecting ports, reroutes and requests never ask it. The default holds nothing, which
 *                             makes an input built without it <b>literally</b> the input the planner received before
 *                             ADR-085
 * @param storeExcluded        whether a storage location is never a target for a key, whatever else it says (package
 *                             mode, issue #40, owner decision E3: an empty rack bay without a Package Filter takes no
 *                             package, because a bay holds one key and a box is its own key). Asked by every path that
 *                             stores into a location ({@code JobPlanner#collectStorage}: the store plan, every reroute
 *                             into storage and the relocation stage) before the store filter, so an excluded location
 *                             costs no estimate and no live call and adds no reason. The default excludes nothing,
 *                             which makes an input built without it <b>literally</b> the input the planner received
 *                             before package mode
 * @param heldAsContents       how much of what a key <b>carries</b> a storage location holds or is being brought, for a
 *                             place that stores a container's contents instead of the container (issue #60, ADR-088
 *                             D1): a fluid bay, which the item index counts nothing at, answers the millibuckets of the
 *                             fluid inside {@code key} that it holds plus those on their way to it. A value above 0
 *                             counts as the location's holding when storing (consolidation and the home rule), so the
 *                             unit is only ever compared as "more" or "less". Asked by every path that stores into a
 *                             location ({@code JobPlanner#collectStorage}), only for a location that may take the key.
 *                             The default is 0 everywhere, which makes an input built without it <b>literally</b> the
 *                             input the planner received before
 * @param keptAsItem           whether a storage location must not take a key because it would not keep it as an item:
 *                             a fluid bay drains a filled container, and something still waits for that container
 *                             itself ({@code core.stock.AwaitedItems}, ADR-089 amendment). Asked by every path that
 *                             stores into a location ({@code JobPlanner#collectStorage}: the store and collect plans
 *                             and every reroute into storage, one with advisory filters included; a reroute offers
 *                             such a location after the places that keep the item and before every port or output
 *                             that did not ask for it, {@code JobPlanner#planReroute}). A reroute asks it about input
 *                             stations too: one it names comes after those locations ({@code COLLECT} and
 *                             {@code STORE} reroutes; a plan never targets an input). While one that the filter
 *                             allows exists, the store plan offers the key no overflow port either. Asked after the
 *                             store filter and before the estimate, so it
 *                             costs no live call and is never remembered as a refusal. An input or collect plan that
 *                             skipped a location for it and planned nothing reports
 *                             {@link NoJobReason#AWAITED_AS_ITEM}. The default keeps nothing out, which makes an input
 *                             built without it <b>literally</b> the input the planner received before
 * @param liveSimulationBudget maximum number of live callback calls per planner run (bounds the cost of a full
 *                             warehouse or a long fall-through)
 * @param <K>                  item key type
 * @param <L>                  location type
 */
public record PlannerInput<K, L>(int craneBranch, double craneX, double craneY, CraneSpeeds speeds, TravelCost travel,
        int transferTicks,
        ToIntFunction<? super K> carryLimit, Function<? super K, ?> itemType, StockView<K, L> stock,
        ReservationView<K, L> reservations, List<OpenRequest<K, L>> requests, List<SupplyNeed<K, L>> supplies,
        List<L> storageLocations, List<L> inputs, List<L> outputs, List<L> ports, List<L> collectSources,
        Function<? super L, InventorySnapshot<K>> collectBuffers,
        Function<? super L, InventorySnapshot<K>> inputBuffers, int inputCursor, LocationAvailability<L> available,
        JobPlanner.InsertEstimate<K, L> insertEstimate, JobPlanner.LiveExtract<K, L> liveExtract,
        JobPlanner.LiveInsert<K, L> liveInsert, BiPredicate<? super L, ? super K> insertRefused,
        BiPredicate<? super L, ? super K> extractRefused, Predicate<? super L> allOrNothing,
        Predicate<? super L> roomBound, ToIntFunction<? super K> stackSize,
        BiFunction<? super L, ? super K, FilterMatch> storeFilter, ToIntFunction<? super L> storePriority,
        ToIntFunction<? super L> portRank, ToLongFunction<? super K> storeHeadroom, FillSupply<K, L> fillSupply,
        TankSupply<K, L> tankSupply, List<RelocateNeed<K>> relocations, BiPredicate<? super L, ? super K> relocateTarget,
        BiPredicate<? super L, ? super K> storeHeld, BiPredicate<? super L, ? super K> storeExcluded,
        ToLongBiFunction<? super L, ? super K> heldAsContents, BiPredicate<? super L, ? super K> keptAsItem,
        int liveSimulationBudget) {
    /**
     * The store headroom of a warehouse no stock rule governs: every key may always be stored (M15, issue #3). It is
     * the builder's default, so an aisle without rules plans exactly as it did before M15.
     */
    public static final ToLongFunction<Object> UNLIMITED_HEADROOM = key -> Long.MAX_VALUE;
    /**
     * The storage priority of a warehouse in which no location was prioritised: 0 everywhere (M16, issue #11). It is
     * the builder's default, and because the ranking key compares {@code 0} with {@code 0} for every pair of
     * candidates, an input built without {@link Builder#storePriority} is <b>literally</b> the input the planner
     * received before M16 — which is what makes the existing test suite the regression proof of "no priority set
     * behaves exactly as before".
     */
    public static final ToIntFunction<Object> NO_PRIORITY = location -> 0;
    /**
     * The port rank of a warehouse whose ports all request: 0 everywhere (M17, issue #12). It is the builder's default
     * and is only ever called for entries of {@link #ports()}, which is empty by default, so an input built without
     * {@link Builder#ports} is <b>literally</b> the input the planner received before M17.
     */
    public static final ToIntFunction<Object> NO_PORT_RANK = location -> 0;

    /**
     * The collect snapshot of an aisle that has no collecting port: nothing, for every location (M18, issue #13). It is
     * the builder's default and is only ever called for entries of {@link #collectSources()}, which is empty by default,
     * so an input built without either is <b>literally</b> the input the planner received before M18.
     */
    public static <K> Function<Object, InventorySnapshot<K>> nothingCollected() {
        return location -> InventorySnapshot.empty();
    }

    /**
     * What driving from one rack position to another costs the crane, in ticks (M21, ADR-033).
     * <p>
     * The planner learns nothing about rail networks: it asks this and ranks by the answer. A warehouse of one aisle
     * hands it {@link #straight}, which ignores the branches and is literally
     * {@link TravelTimeModel#travelTicks} — so "a warehouse that does not bend plans exactly as it did before M21" is
     * a property of the type, not a claim about the code. A warehouse with corners hands it a cost that counts the
     * route's blocks <b>and its quarter turns</b> ({@code crane.turnPenaltyBlocks}).
     * <p>
     * Unreachable is not this function's business: a rack the crane cannot drive to is dropped by
     * {@link PlannerInput#available()}, exactly like one in an unloaded chunk. An implementation that has no route
     * anyway answers {@link TravelTimeModel#UNAVAILABLE}, which ranks last and never becomes a job.
     */
    @FunctionalInterface
    public interface TravelCost {
        /** Ticks the crane needs to travel between two rack positions with the arm retracted. */
        long travelTicks(int fromBranch, double fromX, double fromY, int toBranch, double toX, double toY);

        /** The cost of a warehouse of one straight aisle: the branch is ignored, as it was before M21. */
        static TravelCost straight(CraneSpeeds speeds) {
            Objects.requireNonNull(speeds, "speeds");
            return (fromBranch, fromX, fromY, toBranch, toX, toY) ->
                    TravelTimeModel.travelTicks(speeds, fromX, fromY, toX, toY);
        }
    }

    public PlannerInput {
        if (craneBranch < 0)
            throw new IllegalArgumentException("craneBranch must not be negative: " + craneBranch);
        if (!Double.isFinite(craneX) || !Double.isFinite(craneY))
            throw new IllegalArgumentException("crane position must be finite: " + craneX + ", " + craneY);
        Objects.requireNonNull(speeds, "speeds");
        Objects.requireNonNull(travel, "travel");
        if (transferTicks < 0)
            throw new IllegalArgumentException("transferTicks must not be negative: " + transferTicks);
        Objects.requireNonNull(carryLimit, "carryLimit");
        Objects.requireNonNull(itemType, "itemType");
        Objects.requireNonNull(stock, "stock");
        Objects.requireNonNull(reservations, "reservations");
        requests = List.copyOf(requests);
        supplies = List.copyOf(supplies);
        storageLocations = List.copyOf(storageLocations);
        inputs = List.copyOf(inputs);
        outputs = List.copyOf(outputs);
        ports = List.copyOf(ports);
        collectSources = List.copyOf(collectSources);
        Objects.requireNonNull(collectBuffers, "collectBuffers");
        Objects.requireNonNull(inputBuffers, "inputBuffers");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(insertEstimate, "insertEstimate");
        Objects.requireNonNull(liveExtract, "liveExtract");
        Objects.requireNonNull(liveInsert, "liveInsert");
        Objects.requireNonNull(insertRefused, "insertRefused");
        Objects.requireNonNull(extractRefused, "extractRefused");
        Objects.requireNonNull(allOrNothing, "allOrNothing");
        Objects.requireNonNull(roomBound, "roomBound");
        Objects.requireNonNull(stackSize, "stackSize");
        Objects.requireNonNull(storeFilter, "storeFilter");
        Objects.requireNonNull(storePriority, "storePriority");
        Objects.requireNonNull(portRank, "portRank");
        Objects.requireNonNull(storeHeadroom, "storeHeadroom");
        Objects.requireNonNull(fillSupply, "fillSupply");
        Objects.requireNonNull(tankSupply, "tankSupply");
        relocations = List.copyOf(relocations);
        Objects.requireNonNull(relocateTarget, "relocateTarget");
        Objects.requireNonNull(storeHeld, "storeHeld");
        Objects.requireNonNull(storeExcluded, "storeExcluded");
        Objects.requireNonNull(heldAsContents, "heldAsContents");
        Objects.requireNonNull(keptAsItem, "keptAsItem");
        if (liveSimulationBudget < 0)
            throw new IllegalArgumentException("liveSimulationBudget must not be negative: " + liveSimulationBudget);
    }

    /**
     * An open retrieval request as the planner sees it: the output station is a location of the aisle.
     *
     * @param id        request id (reservations of its jobs are counted through
     *                  {@link ReservationView#committedToRequest})
     * @param key       requested item
     * @param remaining amount not delivered yet, at least 1
     * @param output    the output station
     * @param <K>       item key type
     * @param <L>       location type
     */
    public record OpenRequest<K, L>(UUID id, K key, int remaining, L output, RequestKind kind) {
        public OpenRequest {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(output, "output");
            Objects.requireNonNull(kind, "kind");
            if (remaining < 1)
                throw new IllegalArgumentException("remaining must be at least 1: " + remaining);
        }

        /** A {@link RequestKind#STOCK} request: served out of the racks, as every request was before M31. */
        public OpenRequest(UUID id, K key, int remaining, L output) {
            this(id, key, remaining, output, RequestKind.STOCK);
        }
    }

    /**
     * What a fill trip can be made of (M31, issue #21, ADR-073): which empty container and how much fluid a filled key
     * stands for, which bays hold that fluid with room to give, and the bay's live answer. The content layer answers it
     * from the fluid index, the fill ledger and the bay's own {@code simulateFill}; the planner only ranks.
     * <p>
     * {@link #none()} is the builder's default and answers "nothing can be filled" without ever being asked: it is only
     * consulted for a {@link RequestKind#FILL} request, so an input built without it is <b>literally</b> the input the
     * planner received before M31.
     *
     * @param <K> item key type
     * @param <L> location type
     */
    public interface FillSupply<K, L> {
        /**
         * Filled containers that may be on their way to or standing in one production station's buffer at once
         * (issue #55, ADR-089): what the player's Item Drain (1500 mB) and Basin (1000 mB) can take unconsumed. The one
         * number {@code FluidSupply#MAX_IN_FLIGHT} of the production planner repeats; a unit test keeps them equal.
         */
        int MAX_AT_STATION = 2;

        /** The empty container and the millibuckets per container of {@code filledKey}; empty if it cannot be filled. */
        Optional<FillRecipe<K>> recipe(K filledKey);

        /**
         * Filled containers of open fluid lines that stand in the buffer of production station {@code station} right now
         * (issue #55): delivered, and not taken by the player's machine yet. They count against
         * {@link #MAX_AT_STATION} with the trips on their way. One buffer read, asked only for a station with a fluid
         * line to serve.
         */
        default int heldAtStation(L station) {
            return 0;
        }

        /**
         * The ids of <b>every</b> open fluid line of production station {@code station}, also the ones the Recipe
         * Selector's gate keeps out of {@link PlannerInput#supplies()} right now (issue #55 review): a trip a gated line
         * already has in flight still counts against {@link #MAX_AT_STATION}. Empty by default.
         */
        default java.util.Collection<java.util.UUID> fluidLinesAt(L station) {
            return java.util.List.of();
        }

        /**
         * The bays that hold the fluid of {@code filledKey}, each with how many whole containers of it it can still give
         * after what other fill trips already counted on (index order); empty when the fluid is not in the warehouse or
         * all of it is promised.
         */
        List<FillBay<L>> bays(K filledKey);

        /** How many of up to {@code amount} empty containers of {@code emptyKey} the bay could fill right now (live). */
        int liveFill(L bay, K emptyKey, int amount);

        /** Nothing can be filled: the answer of a warehouse without fill requests, and every input before M31. */
        static <K, L> FillSupply<K, L> none() {
            return new FillSupply<>() {
                @Override
                public Optional<FillRecipe<K>> recipe(K filledKey) {
                    return java.util.Optional.empty();
                }

                @Override
                public List<FillBay<L>> bays(K filledKey) {
                    return List.of();
                }

                @Override
                public int liveFill(L bay, K emptyKey, int amount) {
                    return 0;
                }
            };
        }
    }

    /**
     * What one filled container is made of.
     *
     * @param emptyKey     the empty container that is filled
     * @param millibuckets how much fluid one container takes, at least 1
     * @param <K>          item key type
     */
    public record FillRecipe<K>(K emptyKey, int millibuckets) {
        public FillRecipe {
            Objects.requireNonNull(emptyKey, "emptyKey");
            if (millibuckets < 1)
                throw new IllegalArgumentException("millibuckets must be at least 1: " + millibuckets);
        }
    }

    /**
     * A fluid bay a fill trip may fill at.
     *
     * @param bay              the bay
     * @param wholeContainers  how many whole containers it can still give, at least 1
     * @param <L>              location type
     */
    public record FillBay<L>(L bay, int wholeContainers) {
        public FillBay {
            Objects.requireNonNull(bay, "bay");
            if (wholeContainers < 1)
                throw new IllegalArgumentException("wholeContainers must be at least 1: " + wholeContainers);
        }
    }

    /**
     * What pour trips can be made of (issue #70, ADR-093): the content layer answers from the crane roster, the fluid
     * index, the pour ledger and the stations' tank compartments; the planner only ranks and sizes. Every amount is in
     * millibuckets.
     * <p>
     * {@link #none()} is the builder's default and answers "no crane can pour": it is only consulted for a fluid line on
     * the {@link FluidRoute#TANK} route and for a pour reroute, so an input built without it is <b>literally</b> the
     * input the planner received before issue #70.
     *
     * @param <K> item key type (a fluid line's key, the fluid's filled bucket)
     * @param <L> location type
     */
    public interface TankSupply<K, L> {
        /** Whether a crane with a fluid tank serves this plan at all; false makes a tank line wait. */
        boolean canPour();

        /**
         * The most millibuckets of the fluid of {@code key} that one tank of the cranes serving this plan takes now: a
         * tank holding another fluid takes none of it, one holding some of the same fluid takes the rest (spec §5.5).
         * Below 1 the line waits for a tank that can take it, so no crane is ever planned a pump it must refuse. The
         * default is a whole tank whenever {@link #canPour()}.
         */
        default long tankRoom(K key) {
            return canPour() ? TankTrip.CRANE_TANK_MB : 0L;
        }

        /**
         * The bays that hold the fluid of {@code key}, each with its fluid net of every reservation (bucket fills and
         * pours), in index order; empty when the fluid is not in the warehouse or all of it is promised.
         */
        List<TankBay<L>> bays(K key);

        /**
         * The room for the fluid of {@code key} in a tank compartment of production station {@code station}: exactly
         * {@code -1} when no compartment is left for it (both bound to or claimed by other fluids), otherwise the free
         * room net of the pours already on their way to it, at least 0.
         */
        long stationRoom(L station, K key);

        /** The millibuckets on their way to the station for fluid line {@code line}: planned or in a crane's tank. */
        long inFlight(UUID line);

        /**
         * The bays a pour's leftover fluid of {@code key} may be pumped back into, each with its free room for it, in
         * index order.
         */
        List<TankBay<L>> returnBays(K key);

        /** No crane can pour: the answer of a warehouse without crane tanks, and every input before issue #70. */
        static <K, L> TankSupply<K, L> none() {
            return new TankSupply<>() {
                @Override
                public boolean canPour() {
                    return false;
                }

                @Override
                public List<TankBay<L>> bays(K key) {
                    return List.of();
                }

                @Override
                public long stationRoom(L station, K key) {
                    return -1L;
                }

                @Override
                public long inFlight(UUID line) {
                    return 0L;
                }

                @Override
                public List<TankBay<L>> returnBays(K key) {
                    return List.of();
                }
            };
        }
    }

    /**
     * A fluid bay as a pour trip sees it.
     *
     * @param bay          the bay
     * @param millibuckets its fluid net of every reservation ({@link TankSupply#bays}), or its free room
     *                     ({@link TankSupply#returnBays}); never negative
     * @param <L>          location type
     */
    public record TankBay<L>(L bay, long millibuckets) {
        public TankBay {
            Objects.requireNonNull(bay, "bay");
            if (millibuckets < 0)
                throw new IllegalArgumentException("millibuckets must not be negative: " + millibuckets);
        }
    }

    /**
     * One key a Warehouse Optimizer asked to move to a better storage location (issue #46, ADR-079), as the planner sees
     * it.
     *
     * @param id      the optimizer order's entry, which {@link PlanResult#relocationsExhausted()} names when nothing
     *                more of the key fits anywhere better
     * @param key     the item
     * @param movable  how many of it may still move: the free surplus, after open requests, owed containers, production
     *                 ingredients, a stock rule's reserve and the relocations already on their way. At least 1
     * @param heldBack how many of the items no job has reserved at their location are spoken for all the same (open
     *                 requests, owed containers, production ingredients, a reserve): they <b>stay where they lie</b>, and
     *                 they lie in the worst places, because that is where a retrieve takes them from (#47). Without
     *                 this, every trip would leave the free surplus as large as before — the moved items still count —
     *                 and an order would carry the spoken-for items up as well, trip by trip
     * @param merge    a merge need (issue #57, ADR-088): the key is gathered into its home place instead of moved up
     *                 ({@link JobPlanner}'s merge planning); false is the optimise need of issue #46
     * @param <K>      item key type
     */
    public record RelocateNeed<K>(UUID id, K key, long movable, long heldBack, boolean merge) {
        public RelocateNeed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(key, "key");
            if (movable < 1)
                throw new IllegalArgumentException("movable must be at least 1: " + movable);
            heldBack = Math.max(0L, heldBack);
        }

        /** An optimise need: what is held back is counted off, nothing merges (issue #46). */
        public RelocateNeed(UUID id, K key, long movable, long heldBack) {
            this(id, key, movable, heldBack, false);
        }

        /** A need of which nothing is held back. */
        public RelocateNeed(UUID id, K key, long movable) {
            this(id, key, movable, 0L);
        }
    }

    /**
     * One ingredient an open production order still owes its production station, as the planner sees it
     * ({@code docs/warehouse-system.md} §3.5, ADR-024).
     * <p>
     * It is the production side's {@link OpenRequest}: the {@code id} is the order's <b>ingredient line</b>, not the
     * order, so the reservation ledger tracks each ingredient on its own and
     * {@link ReservationView#committedToRequest} answers "how much of this ingredient is already on its way" — the
     * same question the planner asks about a request before it plans a second trip for it.
     *
     * @param id        the ingredient line's id (the {@code SUPPLY} job carries it)
     * @param key       the ingredient
     * @param remaining items not delivered to the station yet, at least 1
     * @param station   the production station they go to
     * @param fluid     whether this is a <b>fluid line</b> (issue #55, ADR-089): {@code key} is then a filled container
     *                  a fluid bay makes, and it is served by a fill trip ({@link JobPlanner#planFluidSupply}) instead of
     *                  a retrieval out of the racks
     * @param route     how a fluid line reaches the station (issue #70, ADR-093): {@link FluidRoute#BUCKET} by fill
     *                  trips, {@link FluidRoute#TANK} by pour trips, and then {@code remaining} is in millibuckets.
     *                  Always {@code BUCKET} for an item ingredient
     * @param fluidOutput whether this is the demand of a <b>fluid output</b> (issue #77, ADR-094) rather than a
     *                  production line: {@code id} is then the output's demand id, {@code station} the output, and the
     *                  trip is a {@code TANK_DELIVER} instead of a {@code POUR}. Only a tank-route fluid need may be one
     * @param portionMb the unit a trip for this need must come in (ADR-095): every planned trip is a multiple of it and
     *                  a bay holding less is no source. A fluid filling station's container need; 1 for every other need
     * @param <K>       item key type
     * @param <L>       location type
     */
    public record SupplyNeed<K, L>(UUID id, K key, int remaining, L station, boolean fluid, FluidRoute route,
            boolean fluidOutput, int portionMb) {
        public SupplyNeed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(station, "station");
            Objects.requireNonNull(route, "route");
            if (remaining < 1)
                throw new IllegalArgumentException("remaining must be at least 1: " + remaining);
            if (route == FluidRoute.TANK && !fluid)
                throw new IllegalArgumentException("only a fluid line can take the tank route");
            if (fluidOutput && route != FluidRoute.TANK)
                throw new IllegalArgumentException("a fluid output is served on the tank route only");
            if (portionMb < 1)
                throw new IllegalArgumentException("portionMb must be at least 1: " + portionMb);
            if (portionMb != 1 && !fluidOutput)
                throw new IllegalArgumentException("only a fluid output's need comes in portions");
        }

        /** Any need but a filling station's: no portion. */
        public SupplyNeed(UUID id, K key, int remaining, L station, boolean fluid, FluidRoute route,
                boolean fluidOutput) {
            this(id, key, remaining, station, fluid, route, fluidOutput, 1);
        }

        /** A production line (issue #70): every supply need before issue #77. */
        public SupplyNeed(UUID id, K key, int remaining, L station, boolean fluid, FluidRoute route) {
            this(id, key, remaining, station, fluid, route, false);
        }

        /** The demand of a fluid output (issue #77): served by {@code TANK_DELIVER} trips in millibuckets. */
        public static <K, L> SupplyNeed<K, L> forFluidOutput(UUID demand, K key, int remainingMb, L output) {
            return forFluidOutput(demand, key, remainingMb, output, 1);
        }

        /**
         * The demand of a fluid output or filling station (ADR-095) whose trips come in whole multiples of
         * {@code portionMb}.
         */
        public static <K, L> SupplyNeed<K, L> forFluidOutput(UUID demand, K key, int remainingMb, L output,
                int portionMb) {
            return new SupplyNeed<>(demand, key, remainingMb, output, true, FluidRoute.TANK, true, portionMb);
        }

        /** An item ingredient, or a fluid line on the bucket route: what every supply need was before issue #70. */
        public SupplyNeed(UUID id, K key, int remaining, L station, boolean fluid) {
            this(id, key, remaining, station, fluid, FluidRoute.BUCKET);
        }

        /** An item ingredient: what every supply need was before ADR-089. */
        public SupplyNeed(UUID id, K key, int remaining, L station) {
            this(id, key, remaining, station, false);
        }

        /** Whether this is a fluid line served by pour trips in millibuckets (issue #70). */
        public boolean poured() {
            return fluid && route == FluidRoute.TANK;
        }
    }

    /**
     * A builder with safe defaults: crane at (0, 0), stopped, no transfer time, no requests or locations, everything
     * available, every key its own item type, unknown capacity estimates, live callbacks that accept and give nothing, no
     * known refusals, no location that takes a carry whole or not at all, no retrieve target sized by its room (and
     * no stack size, so a room-bound target would have to take a whole trip), no store filters
     * ({@link FilterMatch#UNFILTERED} everywhere), no storage priorities
     * ({@link #NO_PRIORITY}, i.e. 0 everywhere), no accepting ports (an empty {@link #ports()} and
     * {@link #NO_PORT_RANK}), unlimited store headroom ({@link #UNLIMITED_HEADROOM}, i.e. no stock rule) and
     * {@link JobPlanner#DEFAULT_LIVE_SIMULATION_BUDGET}, no collecting ports (an empty {@link #collectSources()} and
     * empty collect snapshots). The carry limit has no default.
     */
    public static <K, L> Builder<K, L> builder(StockView<K, L> stock, ReservationView<K, L> reservations) {
        return new Builder<>(stock, reservations);
    }

    /** Builder for {@link PlannerInput}. */
    public static final class Builder<K, L> {
        private final StockView<K, L> stock;
        private final ReservationView<K, L> reservations;
        private int craneBranch;
        private double craneX;
        private double craneY;
        private CraneSpeeds speeds = CraneSpeeds.STOPPED;
        private @Nullable TravelCost travel;
        private int transferTicks;
        private ToIntFunction<? super K> carryLimit;
        private Function<? super K, ?> itemType = key -> key;
        private List<OpenRequest<K, L>> requests = List.of();
        private List<SupplyNeed<K, L>> supplies = List.of();
        private List<L> storageLocations = List.of();
        private List<L> inputs = List.of();
        private List<L> outputs = List.of();
        private List<L> ports = List.of();
        private List<L> collectSources = List.of();
        private Function<? super L, InventorySnapshot<K>> collectBuffers = location -> InventorySnapshot.empty();
        private Function<? super L, InventorySnapshot<K>> inputBuffers = location -> InventorySnapshot.empty();
        private int inputCursor;
        private Predicate<? super L> available = location -> true;
        private JobPlanner.InsertEstimate<K, L> insertEstimate = JobPlanner.InsertEstimate.unknown();
        private JobPlanner.LiveExtract<K, L> liveExtract = (location, key, maxAmount) -> 0;
        private JobPlanner.LiveInsert<K, L> liveInsert = (location, key, amount) -> 0;
        private BiPredicate<? super L, ? super K> insertRefused = (location, key) -> false;
        private BiPredicate<? super L, ? super K> extractRefused = (location, key) -> false;
        private Predicate<? super L> allOrNothing = location -> false;
        private Predicate<? super L> roomBound = location -> false;
        private ToIntFunction<? super K> stackSize = key -> Integer.MAX_VALUE;
        private BiFunction<? super L, ? super K, FilterMatch> storeFilter = (location, key) -> FilterMatch.UNFILTERED;
        private ToIntFunction<? super L> storePriority = NO_PRIORITY;
        private ToIntFunction<? super L> portRank = NO_PORT_RANK;
        private ToLongFunction<? super K> storeHeadroom = UNLIMITED_HEADROOM;
        private FillSupply<K, L> fillSupply = FillSupply.none();
        private TankSupply<K, L> tankSupply = TankSupply.none();
        private List<RelocateNeed<K>> relocations = List.of();
        private BiPredicate<? super L, ? super K> relocateTarget = (location, key) -> true;
        private BiPredicate<? super L, ? super K> storeHeld = (location, key) -> false;
        private BiPredicate<? super L, ? super K> storeExcluded = (location, key) -> false;
        private ToLongBiFunction<? super L, ? super K> heldAsContents = (location, key) -> 0L;
        private BiPredicate<? super L, ? super K> keptAsItem = (location, key) -> false;
        private int liveSimulationBudget = JobPlanner.DEFAULT_LIVE_SIMULATION_BUDGET;

        private Builder(StockView<K, L> stock, ReservationView<K, L> reservations) {
            this.stock = Objects.requireNonNull(stock, "stock");
            this.reservations = Objects.requireNonNull(reservations, "reservations");
        }

        /** The crane on the only branch a warehouse that does not bend has. */
        public Builder<K, L> crane(double x, double y) {
            return crane(RackPosition.FIRST_BRANCH, x, y);
        }

        public Builder<K, L> crane(int branch, double x, double y) {
            this.craneBranch = branch;
            this.craneX = x;
            this.craneY = y;
            return this;
        }

        /**
         * What driving costs. Left unset, it is {@link TravelCost#straight} over {@link #speeds}, which is the formula
         * a single straight aisle always used.
         */
        public Builder<K, L> travel(TravelCost travel) {
            this.travel = travel;
            return this;
        }

        public Builder<K, L> speeds(CraneSpeeds speeds) {
            this.speeds = speeds;
            return this;
        }

        public Builder<K, L> transferTicks(int transferTicks) {
            this.transferTicks = transferTicks;
            return this;
        }

        public Builder<K, L> carryLimit(ToIntFunction<? super K> carryLimit) {
            this.carryLimit = carryLimit;
            return this;
        }

        public Builder<K, L> itemType(Function<? super K, ?> itemType) {
            this.itemType = itemType;
            return this;
        }

        public Builder<K, L> requests(List<OpenRequest<K, L>> requests) {
            this.requests = requests;
            return this;
        }

        public Builder<K, L> supplies(List<SupplyNeed<K, L>> supplies) {
            this.supplies = supplies;
            return this;
        }

        public Builder<K, L> storageLocations(List<L> storageLocations) {
            this.storageLocations = storageLocations;
            return this;
        }

        public Builder<K, L> inputs(List<L> inputs) {
            this.inputs = inputs;
            return this;
        }

        public Builder<K, L> outputs(List<L> outputs) {
            this.outputs = outputs;
            return this;
        }

        /**
         * The aisle's accepting warehouse ports that will take items now ({@link PlannerInput#ports()}). Left out, it is
         * the empty list — the answer of an aisle whose ports all request, and the input the planner received before
         * M17.
         */
        public Builder<K, L> ports(List<L> ports) {
            this.ports = ports;
            return this;
        }

        /**
         * The aisle's collecting warehouse ports that will hand items out now ({@link PlannerInput#collectSources()}).
         * Left out, it is the empty list — the answer of an aisle without a collecting port, and the input the planner
         * received before M18.
         */
        public Builder<K, L> collectSources(List<L> collectSources) {
            this.collectSources = collectSources;
            return this;
        }

        /**
         * The cached snapshot of the inventory behind a collecting port ({@link PlannerInput#collectBuffers()}). Left
         * out, every source answers an empty snapshot, which is what an aisle without collecting ports means.
         */
        public Builder<K, L> collectBuffers(Function<? super L, InventorySnapshot<K>> collectBuffers) {
            this.collectBuffers = collectBuffers;
            return this;
        }

        public Builder<K, L> inputBuffers(Function<? super L, InventorySnapshot<K>> inputBuffers) {
            this.inputBuffers = inputBuffers;
            return this;
        }

        public Builder<K, L> inputCursor(int inputCursor) {
            this.inputCursor = inputCursor;
            return this;
        }

        public Builder<K, L> available(Predicate<? super L> available) {
            this.available = available;
            return this;
        }

        public Builder<K, L> insertEstimate(JobPlanner.InsertEstimate<K, L> insertEstimate) {
            this.insertEstimate = insertEstimate;
            return this;
        }

        public Builder<K, L> liveExtract(JobPlanner.LiveExtract<K, L> liveExtract) {
            this.liveExtract = liveExtract;
            return this;
        }

        public Builder<K, L> liveInsert(JobPlanner.LiveInsert<K, L> liveInsert) {
            this.liveInsert = liveInsert;
            return this;
        }

        public Builder<K, L> insertRefused(BiPredicate<? super L, ? super K> insertRefused) {
            this.insertRefused = insertRefused;
            return this;
        }

        public Builder<K, L> extractRefused(BiPredicate<? super L, ? super K> extractRefused) {
            this.extractRefused = extractRefused;
            return this;
        }

        /**
         * Which locations take a carry whole or not at all ({@link PlannerInput#allOrNothing()}). Left out, no location
         * does, which is the input the planner received before M30.
         */
        public Builder<K, L> allOrNothing(Predicate<? super L> allOrNothing) {
            this.allOrNothing = allOrNothing;
            return this;
        }

        /**
         * Which retrieve targets are sized by their room when the trip is planned ({@link PlannerInput#roomBound()}).
         * Left out, none is, which is the input the planner received before M27.
         */
        public Builder<K, L> roomBound(Predicate<? super L> roomBound) {
            this.roomBound = roomBound;
            return this;
        }

        /**
         * One full stack of a key ({@link PlannerInput#stackSize()}), the smallest trip a room-bound target is given
         * when it cannot take the whole one. Left out, it is {@link Integer#MAX_VALUE}: the whole trip or nothing.
         */
        public Builder<K, L> stackSize(ToIntFunction<? super K> stackSize) {
            this.stackSize = stackSize;
            return this;
        }

        public Builder<K, L> storeFilter(BiFunction<? super L, ? super K, FilterMatch> storeFilter) {
            this.storeFilter = storeFilter;
            return this;
        }

        /**
         * The storage priority of a location ({@link PlannerInput#storePriority()}). Left out, it is
         * {@link PlannerInput#NO_PRIORITY} — the answer of a warehouse in which nothing was prioritised, and the input
         * the planner received before M16.
         */
        public Builder<K, L> storePriority(ToIntFunction<? super L> storePriority) {
            this.storePriority = storePriority;
            return this;
        }

        /**
         * The signed rank of an accepting warehouse port ({@link PlannerInput#portRank()}). Left out, it is
         * {@link PlannerInput#NO_PORT_RANK}, which together with an empty {@link #ports} makes this the input the
         * planner received before M17.
         */
        public Builder<K, L> portRank(ToIntFunction<? super L> portRank) {
            this.portRank = portRank;
            return this;
        }

        /**
         * How many more items of a key the warehouse may still store ({@link PlannerInput#storeHeadroom()}). Left
         * out, it is {@link PlannerInput#UNLIMITED_HEADROOM} — the answer of an aisle that has no stock rules.
         */
        public Builder<K, L> storeHeadroom(ToLongFunction<? super K> storeHeadroom) {
            this.storeHeadroom = storeHeadroom;
            return this;
        }

        /**
         * What fill trips can be made of ({@link PlannerInput#fillSupply()}). Left out, it is {@link FillSupply#none()}
         * — the answer of a warehouse without fill requests, and the input the planner received before M31.
         */
        public Builder<K, L> fillSupply(FillSupply<K, L> fillSupply) {
            this.fillSupply = fillSupply;
            return this;
        }

        /**
         * What pour trips can be made of ({@link PlannerInput#tankSupply()}, issue #70). Left out, it is
         * {@link TankSupply#none()}.
         */
        public Builder<K, L> tankSupply(TankSupply<K, L> tankSupply) {
            this.tankSupply = tankSupply;
            return this;
        }

        /**
         * What the warehouse's optimizers asked to move ({@link PlannerInput#relocations()}). Left out, it is the empty
         * list — the answer of a warehouse without an optimizer order, and the input the planner received before issue
         * #46.
         */
        public Builder<K, L> relocations(List<RelocateNeed<K>> relocations) {
            this.relocations = relocations;
            return this;
        }

        /**
         * Whether a location may receive a relocation of a key at all ({@link PlannerInput#relocateTarget()}). Left out,
         * every location may.
         */
        public Builder<K, L> relocateTarget(BiPredicate<? super L, ? super K> relocateTarget) {
            this.relocateTarget = relocateTarget;
            return this;
        }

        /**
         * Which keys must stay in which input station ({@link PlannerInput#storeHeld()}, ADR-085). Left out, nothing is
         * held, which is the input the planner received before the Recipe Selector.
         */
        public Builder<K, L> storeHeld(BiPredicate<? super L, ? super K> storeHeld) {
            this.storeHeld = storeHeld;
            return this;
        }

        /**
         * Which storage locations are never a target for which key ({@link PlannerInput#storeExcluded()}, package mode).
         * Left out, none is, which is the input the planner received before package mode.
         */
        public Builder<K, L> storeExcluded(BiPredicate<? super L, ? super K> storeExcluded) {
            this.storeExcluded = storeExcluded;
            return this;
        }

        /**
         * Which storage locations would not keep a key as an item and must not take it now
         * ({@link PlannerInput#keptAsItem()}). Left out, none is.
         */
        public Builder<K, L> keptAsItem(BiPredicate<? super L, ? super K> keptAsItem) {
            this.keptAsItem = keptAsItem;
            return this;
        }

        public Builder<K, L> liveSimulationBudget(int liveSimulationBudget) {
            this.liveSimulationBudget = liveSimulationBudget;
            return this;
        }

        /**
         * What a location holds of the contents of a key ({@link PlannerInput#heldAsContents()}, issue #60). Left out,
         * nothing holds anything that way.
         */
        public Builder<K, L> heldAsContents(ToLongBiFunction<? super L, ? super K> heldAsContents) {
            this.heldAsContents = heldAsContents;
            return this;
        }

        public PlannerInput<K, L> build() {
            return new PlannerInput<>(craneBranch, craneX, craneY, speeds,
                    travel != null ? travel : TravelCost.straight(speeds), transferTicks, carryLimit, itemType, stock,
                    reservations,
                    requests, supplies, storageLocations, inputs, outputs, ports, collectSources, collectBuffers,
                    inputBuffers, inputCursor, LocationAvailability.of(available),
                    insertEstimate, liveExtract, liveInsert, insertRefused, extractRefused, allOrNothing, roomBound,
                    stackSize, storeFilter, storePriority,
                    portRank, storeHeadroom, fillSupply, tankSupply, relocations, relocateTarget, storeHeld, storeExcluded,
                    heldAsContents, keptAsItem, liveSimulationBudget);
        }
    }
}
