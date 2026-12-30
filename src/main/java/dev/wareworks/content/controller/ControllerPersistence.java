package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneTrafficClaim;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.KeeperRule;
import dev.wareworks.content.station.SelectorHold;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.BranchGeometry;
import dev.wareworks.core.address.Heading;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.address.StorageAddress;
import dev.wareworks.core.inventory.StockView;
import dev.wareworks.core.job.RelocationReason;
import dev.wareworks.core.job.RequestKind;
import dev.wareworks.core.job.RetrievalRequest;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.optimizer.OptimizerLimits;
import dev.wareworks.core.optimizer.OptimizerOrder;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.RuleUnit;
import dev.wareworks.core.stock.StockRule;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.core.stock.StockRules;
import dev.wareworks.core.warehouse.AisleMembership;
import dev.wareworks.core.warehouse.AisleNames;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.core.warehouse.LocationRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;

/**
 * NBT form of a warehouse controller's persistent state ({@code docs/warehouse-system.md} §3.3):
 * <pre>
 * Layout:     { Facing: "east", Length: int, Height: int }            (absent without dock; the branch at the dock)
 * Network:    { Branches: [ { D: int[2] origin offset from the dock, H: "south", L: int, C: "B" } ],
 *               Lines:    [ { A: 0|1, F: int, D: int[2], C: "B" } ] }  (absent while the warehouse is one aisle)
 * Names:      [ { C: "A", N: "Ores" } ]                                (absent while no aisle has a name, M25)
 * Locations:  [ { X: int, Y: int, Side: "L"|"R", Kind: "STORAGE"|"INPUT"|"OUTPUT",
 *                 Stock: [ { Item: &lt;ItemKey&gt;, Count: long } ] } ]    (Stock only for STORAGE)
 * Misaligned: int[] (x, y, side ordinal) per position
 * Requests:   [ { Id: UUID, Item: &lt;ItemKey&gt;, Requested: int, Remaining: int,
 *                 Destination: int[3] (offset from the controller),
 *                 Kind?: "FILL" } ]                                    (queue order; Kind absent = STOCK, M31)
 * StockRules: [ { X: int, Y: int, Side: "L"|"R",
 *                 Rules: [ { Item: &lt;ItemKey&gt;, Min: long, Max: long, Reserve: long,
 *                            Unit?: "fluid" } ] } ]                 (keeper order; Unit absent = items, M31)
 * ChunkKeep:  { GaveUp: true, Work: long }                              (absent unless the aisle gave up, M19)
 * Cranes:     [ { N: int, D: int[3] dock offset from the controller, B: int, X: int, S?: true,
 *                 PB: int, PX: double, Traffic: { Route?, StopB?, StopX?, For?, Since? } } ]
 *                                                  (absent while the warehouse has one crane, issue #14)
 * OptimizerOrders: [ { Rack: { X, Y, Side, B? }, State: "RUNNING"|"FINISHED"|"OUT_OF_TRIPS"|"CANCELLED",
 *                      Trips: int, Moved: long,
 *                      Entries:  [ { Id: UUID, Item: &lt;ItemKey&gt;, State: "OPEN"|"DONE"|..., Moved: long } ],
 *                      InFlight?: [ { Job: UUID, Entry: UUID } ] } ]
 *                                                  (oldest first; absent while no optimizer order exists, issue #46)
 * </pre>
 * The stock rules are the controller's own copy of what the aisle's warehouse stock keepers hold. They are saved
 * <b>here</b> rather than only in the keepers, because a rule gates item movement in both directions and a keeper's
 * chunk can be unloaded while the controller plans: after a load the copy is there before the first tick
 * ({@link AisleStockRules}).
 * Items are stored as count-less {@link ItemKey}s next to a {@code long} count, so {@code ItemStack.save} is never
 * called with a count above 99 or with an empty stack. Request destinations are stored relative to the controller, so
 * they stay right when a structure is moved without rotation. Writing never throws (an entry that fails is skipped and
 * logged); reading never throws and skips invalid entries.
 */
final class ControllerPersistence {
    static final String LAYOUT_TAG = "Layout";
    /**
     * The rail network beyond the branch at the dock (M21, ADR-033), <b>written only while the warehouse really has
     * more than one aisle</b>. Everything a warehouse of one aisle is stays in {@link #LAYOUT_TAG} exactly as it was,
     * so a world saved on 0.5.0 loads, and saves again, byte for byte.
     * <p>
     * Origins are offsets from the <b>dock</b>, which is always the block in front of the controller, so they are
     * relative like the request destinations are and a structure moved without rotation keeps its addresses. The
     * links where two aisles meet are <b>derived</b> from the branch list and never saved, so a save can never
     * contradict the rails that are there.
     */
    static final String NETWORK_TAG = "Network";
    /**
     * The names a player has given this warehouse's aisles (M25, issue #15, ADR-038), keyed by aisle letter and
     * written only while at least one aisle has one:
     * <pre>
     * Names: [ { C: "A", N: "Ores" }, { C: "B", N: "Metals" } ]
     * </pre>
     * <b>Top level, deliberately not inside {@link #NETWORK_TAG}.</b> {@link #writeNetwork} returns having written
     * nothing at all while the warehouse is one straight aisle with no pinned line, which is every warehouse built
     * before M21 — and those are exactly the warehouses a name is most useful on. Keeping the names in their own tag
     * lets a one-aisle warehouse carry one, and it leaves the "a straight warehouse has no {@code Network} tag"
     * property of that method untouched.
     */
    static final String NAMES_TAG = "Names";
    static final String LOCATIONS_TAG = "Locations";
    static final String MISALIGNED_TAG = "Misaligned";
    static final String REQUESTS_TAG = "Requests";
    static final String PRODUCTION_ORDERS_TAG = "ProductionOrders";
    static final String STOCK_RULES_TAG = "StockRules";
    static final String STOCK_PAUSES_TAG = "StockPauses";
    /** The fluids' own safety stop (issue #82, ADR-096 P4), written only while one exists. */
    static final String FLUID_PAUSES_TAG = "FluidPauses";
    static final String CHUNK_KEEP_TAG = "ChunkKeep";
    /** The cranes of a warehouse with several and the last claim this controller knew of each (issue #14, ADR-075). */
    static final String CRANES_TAG = "Cranes";
    /** The Warehouse Optimizer orders, running and finished (issue #46, ADR-079). */
    static final String OPTIMIZER_ORDERS_TAG = "OptimizerOrders";
    /**
     * Recipe Selector holds armed while their station was not loaded (ADR-085, I5, review fix); written only while
     * there is one.
     */
    static final String SELECTOR_HOLDS_TAG = "SelectorHolds";
    private static final String HOLD = "Hold";
    /**
     * What was last seen of each Recipe Selector station: its return input and its selection (ADR-085, I7, re-review
     * fix); written only while the aisle has a selector station.
     */
    static final String SELECTOR_LAST_SEEN_TAG = "SelectorLastSeen";
    private static final String RETURN_INPUT = "Return";
    private static final String SELECTION = "Selection";
    /** The fluid return (a Fluid Intake's rack) of a {@code SelectorLastSeen} entry (issue #91); absent in old saves. */
    private static final String FLUID_RETURN = "FluidReturn";
    /** The fluid of a fluid line (issue #91, R8) of a {@code SelectorLastSeen} entry; absent for an item line and in old saves. */
    private static final String SELECTION_FLUID = "SelectionFluid";
    /** Bound on the pending holds one save may contain: one per production station at most. */
    private static final int MAX_SAVED_HOLDS = 256;
    private static final String OPTIMIZER_RACK = "Rack";
    private static final String TRIPS = "Trips";
    private static final String MOVED = "Moved";
    private static final String ENTRIES = "Entries";
    /** Why an ended optimizer entry moved nothing (more), by name (issue #53); absent while it has none. */
    private static final String END_REASON = "EndReason";
    /** An order's mode (issue #57), written only for a merge order: absent reads as optimise. */
    private static final String ORDER_MODE = "Mode";
    private static final String IN_FLIGHT = "InFlight";
    private static final String TRIP_JOB = "Job";
    private static final String TRIP_ENTRY = "Entry";
    private static final String CRANE_NUMBER = "N";
    private static final String CRANE_DOCK = "D";
    private static final String CRANE_SITE_BRANCH = "B";
    private static final String CRANE_SITE_X = "X";
    private static final String CRANE_STRANDED = "S";
    private static final String CRANE_POSE_BRANCH = "PB";
    private static final String CRANE_POSE_X = "PX";
    private static final String CRANE_CLAIM = "Traffic";
    private static final String CRANE_JOB = "Job";
    private static final int DOCK_OFFSET_INTS = 3;
    private static final String GAVE_UP = "GaveUp";
    private static final String WORK = "Work";
    private static final String CAUSE = "Cause";
    private static final String UNRECOVERED = "Unrecovered";
    private static final String RULES = "Rules";
    private static final String MINIMUM = "Min";
    private static final String MAXIMUM = "Max";
    private static final String RESERVE = "Reserve";
    /** What a stock rule counts (M31): {@code "fluid"} for a fluid rule, absent for an item rule. */
    private static final String UNIT = "Unit";
    /** Bound on keepers one save may list, whatever the aisle geometry allows. */
    private static final int MAX_SAVED_KEEPERS = 256;
    private static final String ID = "Id";
    private static final String STATION = "Station";
    private static final String RESULT = "Result";
    /** A fluid order's fluid (issue #82): such an order has no {@link #RESULT}, so an older build drops it. */
    private static final String RESULT_FLUID = "ResultFluid";
    private static final String RESULT_AMOUNT = "ResultAmount";
    private static final String STATE = "State";
    private static final String PRODUCED = "Produced";
    private static final String STOCK_SEEN = "StockSeen";
    private static final String PROMISED = "Promised";
    private static final String LINE_LIST = "Lines";
    private static final String REQUIRED = "Required";
    private static final String DELIVERED = "Delivered";
    /** The filter a supply line pays (ADR-082); absent on every exact line. */
    private static final String CHOICE = "Choice";
    private static final String FLUID = "Fluid";
    /** How a fluid line reaches its station (issue #70, ADR-093): {@code "TANK"} on a tank line only; absent is bucket. */
    private static final String ROUTE = "Route";
    private static final String CREDITED = "Credited";
    private static final String REQUEST = "Request";
    /** Marks an order the warehouse started by itself to refill a stock rule (M15 part 2). */
    private static final String RESTOCK = "Restock";
    /**
     * The ingredient line of another order this one is a step for (M20): the only thing a production plan is stored as
     * ({@code ProductionOrder#parentLine}).
     */
    private static final String PARENT = "Parent";
    /** A Recipe Selector order's return input (ADR-085, {@code ProductionOrder#selectorReturn}); only when it has one. */
    private static final String SELECTOR_RETURN = "SelectorReturn";
    /** A Recipe Selector order's runs ({@code ProductionOrder#selectorRuns}); only for a bound order. */
    private static final String SELECTOR_RUNS = "SelectorRuns";
    /** Bound on the production orders one save may contain, whatever {@code maxProductionOrders} allows. */
    private static final int MAX_SAVED_ORDERS = 256;
    private static final String REQUESTED = "Requested";
    private static final String REMAINING = "Remaining";
    private static final String DESTINATION = "Destination";
    /**
     * The kind of a request (M31, issue #21): written only for a {@link RequestKind#FILL} request, so a world without
     * fill requests saves exactly what it saved before, and a request without the tag — every request an older world
     * saved — reads as {@link RequestKind#STOCK}.
     */
    private static final String REQUEST_KIND = "Kind";
    /** Ints of a destination offset: dx, dy, dz. */
    private static final int OFFSET_INTS = 3;
    private static final String FACING = "Facing";
    private static final String LENGTH = "Length";
    private static final String HEIGHT = "Height";
    private static final String X = "X";
    private static final String Y = "Y";
    private static final String SIDE = "Side";
    /**
     * Branch of a rack position, <b>written only when it is not</b> {@link RackPosition#FIRST_BRANCH} (M21, ADR-033),
     * so a warehouse with one aisle — every warehouse up to 0.5.0 — saves exactly the bytes it did before the field
     * existed, and an absent {@code B} reads as branch 0.
     */
    private static final String BRANCH = "B";
    private static final String KIND = "Kind";
    private static final String STOCK = "Stock";
    private static final String ITEM = "Item";
    private static final String COUNT = "Count";
    /** Ints per misaligned position in the flat array: x, y, side ordinal. */
    private static final int INTS_PER_POSITION = 3;
    /**
     * Branches of the misaligned positions, one int per entry of {@link #MISALIGNED_TAG} and in the same order. A
     * <b>parallel</b> array rather than a fourth int per entry, and written only when at least one branch is not
     * {@link RackPosition#FIRST_BRANCH}: that keeps {@link #MISALIGNED_TAG} itself byte-identical on a one-aisle
     * warehouse, and an array of the wrong length is ignored rather than shifting every position by one.
     */
    private static final String MISALIGNED_BRANCHES_TAG = "MisalignedBranches";
    private static final Side[] SIDES = Side.values();

    private static final String BRANCHES = "Branches";
    private static final String LINES = "Lines";
    private static final String ORIGIN = "D";
    private static final String HEADING = "H";
    private static final String BRANCH_LENGTH = "L";
    private static final String LETTER = "C";
    /** The name of one aisle inside {@link #NAMES_TAG}; the letter it belongs to is written as {@link #LETTER}. */
    private static final String NAME = "N";
    /**
     * Entries of {@link #NAMES_TAG} one read walks. A warehouse has at most {@value StorageAddress#AISLE_COUNT} aisle
     * letters, so a longer list is not one this mod wrote, and the rest of it is ignored rather than walked.
     */
    private static final int MAX_SAVED_NAMES = StorageAddress.AISLE_COUNT;
    private static final String LINE_AXIS = "A";
    private static final String LINE_FIXED = "F";
    /** Ints of a branch origin offset: dx, dz (every branch lies at the dock's own level). */
    private static final int ORIGIN_INTS = 2;

    /** Saved aisle direction and size; the dock position is always in front of the controller. */
    record SavedLayout(Direction facing, AisleGeometry geometry) {
    }

    /**
     * The saved shape of a warehouse beyond its first aisle: the further branches in index order (the first one is
     * {@link SavedLayout}) and the lines the aisle letters are pinned to ({@link BranchTable}).
     */
    record SavedNetwork(List<BranchGeometry> branches, List<Optional<Character>> letters,
                        List<Map.Entry<Long, BranchTable.Entry>> lines) {
        static final SavedNetwork NONE = new SavedNetwork(List.of(), List.of(), List.of());

        SavedNetwork {
            branches = List.copyOf(Objects.requireNonNull(branches, "branches"));
            letters = List.copyOf(Objects.requireNonNull(letters, "letters"));
            lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        }

        boolean isEmpty() {
            return branches.isEmpty() && lines.isEmpty();
        }
    }

    /** Saved membership and per-location stock counts (positive counts only). */
    record SavedLocations(List<LocationRecord> records, List<RackPosition> misaligned,
                          Map<RackPosition, Map<ItemKey, Long>> stock) {
    }

    /**
     * The chunk-hold give-up flag and the fingerprint of the work it refuses (M19, §11.4). The <b>one</b> thing the
     * chunk-loading feature saves: the hold itself is derived state and the tickets are NeoForge's own saved data, but
     * the bound "this aisle may not hold again until its work really changes" has to outlive the block entity instance —
     * the work it refuses is saved too, so a flag that did not would let every reload take the whole footprint again for
     * work that had already proved unservable (M19 review).
     */
    record SavedChunkKeep(boolean gaveUp, long workFingerprint) {
        static final SavedChunkKeep NONE = new SavedChunkKeep(false, 0L);
    }

    /** The saved cranes of a warehouse with several, in crane order, and the last thing known of each dock's crane. */
    record SavedCranes(List<CraneMember> members, Map<BlockPos, CraneTraffic.Known> known,
                       Map<BlockPos, TransportJob<ItemKey, RackPosition>> jobs) {
        static final SavedCranes NONE = new SavedCranes(List.of(), Map.of(), Map.of());

        SavedCranes {
            members = List.copyOf(Objects.requireNonNull(members, "members"));
            known = Map.copyOf(Objects.requireNonNull(known, "known"));
            jobs = Map.copyOf(Objects.requireNonNull(jobs, "jobs"));
        }
    }

    private ControllerPersistence() {
    }

    /**
     * Writes the branch at the dock, in exactly the three fields a warehouse has always written: its direction, the
     * number of rails of its first aisle and the mast height. A warehouse that bends writes the rest into
     * {@link #NETWORK_TAG}, so this tag means the same thing it always did and an older version reading a newer save
     * still finds the straight aisle.
     */
    static void writeLayout(CompoundTag tag, @Nullable WarehouseLayout layout) {
        if (layout == null)
            return;
        CompoundTag layoutTag = new CompoundTag();
        layoutTag.putString(FACING, layout.facing().getSerializedName());
        layoutTag.putInt(LENGTH, layout.geometry().length());
        layoutTag.putInt(HEIGHT, layout.geometry().height());
        tag.put(LAYOUT_TAG, layoutTag);
    }

    /**
     * Writes the branches beyond the first one and the pinned lines — and <b>nothing at all</b> while the warehouse is
     * a single straight aisle with no line pinned, which is every warehouse built up to 0.5.0.
     */
    static void writeNetwork(CompoundTag tag, @Nullable WarehouseLayout layout, BranchTable table) {
        if (layout == null)
            return;
        List<Map.Entry<Long, BranchTable.Entry>> lines = table.entries();
        if (layout.branchCount() <= 1 && lines.isEmpty())
            return;
        ListTag branches = new ListTag();
        for (int i = RackPosition.FIRST_BRANCH + 1; i < layout.branchCount(); i++) {
            BranchGeometry branch = layout.network().branch(i);
            CompoundTag entry = new CompoundTag();
            entry.putIntArray(ORIGIN, new int[] { branch.originDx(), branch.originDz() });
            entry.putString(HEADING, branch.heading().name());
            entry.putInt(BRANCH_LENGTH, branch.length());
            layout.branch(i).letter().ifPresent(letter -> entry.putString(LETTER, String.valueOf(letter)));
            branches.add(entry);
        }
        ListTag lineList = new ListTag();
        for (Map.Entry<Long, BranchTable.Entry> line : lines) {
            CompoundTag entry = new CompoundTag();
            entry.putInt(LINE_AXIS, (int) (line.getKey() >> 32));
            entry.putInt(LINE_FIXED, (int) (long) line.getKey());
            entry.putIntArray(ORIGIN, new int[] { line.getValue().originDx(), line.getValue().originDz() });
            entry.putString(LETTER, String.valueOf(line.getValue().letter()));
            lineList.add(entry);
        }
        CompoundTag network = new CompoundTag();
        network.put(BRANCHES, branches);
        network.put(LINE_LIST, lineList);
        tag.put(NETWORK_TAG, network);
    }

    /**
     * Reads the further branches and the pinned lines; an absent, malformed or over-long entry is skipped, so a
     * warehouse always ends up with a valid network — at worst the single aisle {@link #readLayout} describes.
     */
    static SavedNetwork readNetwork(CompoundTag tag) {
        if (!tag.contains(NETWORK_TAG, Tag.TAG_COMPOUND))
            return SavedNetwork.NONE;
        CompoundTag network = tag.getCompound(NETWORK_TAG);
        List<BranchGeometry> branches = new ArrayList<>();
        List<Optional<Character>> letters = new ArrayList<>();
        letters.add(Optional.empty()); // the branch at the dock takes the controller's own value box
        ListTag list = network.getList(BRANCHES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            if (branches.size() + 1 >= StorageAddress.AISLE_COUNT)
                break;
            CompoundTag entry = list.getCompound(i);
            int[] origin = entry.getIntArray(ORIGIN);
            Heading heading = headingOf(entry.getString(HEADING));
            int length = entry.getInt(BRANCH_LENGTH);
            if (origin.length != ORIGIN_INTS || heading == null || length < 0 || length > AisleGeometry.MAX_LENGTH) {
                Wareworks.LOGGER.warn("Skipping an unreadable warehouse aisle in a saved network");
                break; // the branches after it would carry the wrong indices, so the network stops here
            }
            branches.add(new BranchGeometry(branches.size() + 1, origin[0], origin[1], heading, length));
            letters.add(letterOf(entry.getString(LETTER)));
        }
        List<Map.Entry<Long, BranchTable.Entry>> lines = new ArrayList<>();
        ListTag lineList = network.getList(LINE_LIST, Tag.TAG_COMPOUND);
        for (int i = 0; i < lineList.size() && lines.size() < BranchTable.MAX_ENTRIES; i++) {
            CompoundTag entry = lineList.getCompound(i);
            int[] origin = entry.getIntArray(ORIGIN);
            Optional<Character> letter = letterOf(entry.getString(LETTER));
            int axis = entry.getInt(LINE_AXIS);
            if (origin.length != ORIGIN_INTS || letter.isEmpty() || axis < 0 || axis > 1)
                continue;
            long key = ((long) axis << 32) | (entry.getInt(LINE_FIXED) & 0xFFFFFFFFL);
            lines.add(Map.entry(key, new BranchTable.Entry(letter.get(), origin[0], origin[1])));
        }
        return new SavedNetwork(branches, letters.subList(0, branches.size() + 1), lines);
    }

    @Nullable
    private static Heading headingOf(String name) {
        for (Heading heading : Heading.values()) {
            if (heading.name().equals(name))
                return heading;
        }
        return null;
    }

    private static Optional<Character> letterOf(String text) {
        if (text.length() != 1 || !StorageAddress.isValidAisle(text.charAt(0)))
            return Optional.empty();
        return Optional.of(text.charAt(0));
    }

    /**
     * Writes the aisle names, and <b>nothing at all</b> while no aisle of this warehouse has one — which is every
     * warehouse up to 0.7.0, so such a save stays byte for byte what it was (see {@link #NAMES_TAG}).
     * <p>
     * The names come out of {@link AisleNames#entries()}, which is already bounded to the aisle letters, in letter
     * order and re-sanitised, so there is nothing left to check here and the bytes of two equal name tables are equal.
     */
    static void writeNames(CompoundTag tag, AisleNames names) {
        if (names.isEmpty())
            return;
        ListTag list = new ListTag();
        names.entries().forEach((letter, name) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString(LETTER, String.valueOf(letter));
            entry.putString(NAME, name);
            list.add(entry);
        });
        tag.put(NAMES_TAG, list);
    }

    /**
     * Reads the aisle names; an absent, malformed or over-long entry is <b>skipped</b>, exactly as in
     * {@link #readNetwork}, because the input is a save, a command or a hand-edited world and one unusable entry must
     * not cost the readable ones.
     * <p>
     * The tag is only walked here: {@link AisleNames#AisleNames(Map)} does the per-entry filtering — a letter that is
     * not an aisle letter and a name that sanitises to blank are dropped there, each at the cost of itself and nothing
     * else — and the table is bounded by the {@value StorageAddress#AISLE_COUNT} aisle letters whatever the list
     * claims, so a crafted tag cannot widen it.
     * <p>
     * The walk itself stops after {@value #MAX_SAVED_NAMES} entries, because a warehouse has no more aisle letters
     * than that and a longer list is therefore not one this mod wrote. A letter listed twice inside that window keeps
     * the last of its entries; nothing this mod writes ever lists one twice.
     */
    static AisleNames readNames(CompoundTag tag) {
        if (!tag.contains(NAMES_TAG, Tag.TAG_LIST))
            return new AisleNames();
        ListTag list = tag.getList(NAMES_TAG, Tag.TAG_COMPOUND);
        Map<Character, String> names = new LinkedHashMap<>();
        int entries = Math.min(list.size(), MAX_SAVED_NAMES);
        for (int i = 0; i < entries; i++) {
            CompoundTag entry = list.getCompound(i);
            letterOf(entry.getString(LETTER)).ifPresent(letter -> names.put(letter, entry.getString(NAME)));
        }
        return new AisleNames(names);
    }

    static Optional<SavedLayout> readLayout(CompoundTag tag) {
        if (!tag.contains(LAYOUT_TAG, Tag.TAG_COMPOUND))
            return Optional.empty();
        CompoundTag layoutTag = tag.getCompound(LAYOUT_TAG);
        Direction facing = Direction.byName(layoutTag.getString(FACING));
        if (facing == null || !facing.getAxis().isHorizontal())
            return Optional.empty();
        int length = Mth.clamp(layoutTag.getInt(LENGTH), 0, AisleGeometry.MAX_LENGTH);
        int height = Mth.clamp(layoutTag.getInt(HEIGHT), AisleGeometry.MIN_HEIGHT, AisleGeometry.MAX_HEIGHT);
        return Optional.of(new SavedLayout(facing, AisleGeometry.of(length, height)));
    }

    static void writeLocations(CompoundTag tag, AisleMembership membership, StockView<ItemKey, RackPosition> stock,
                               HolderLookup.Provider registries) {
        ListTag locations = new ListTag();
        for (LocationRecord record : membership.records()) {
            try {
                locations.add(writeRecord(record, stock, registries));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save warehouse location {}", record, e);
            }
        }
        tag.put(LOCATIONS_TAG, locations);

        List<RackPosition> misaligned = List.copyOf(membership.misalignedPositions());
        int[] packed = new int[misaligned.size() * INTS_PER_POSITION];
        int[] branches = new int[misaligned.size()];
        boolean anyBranch = false;
        for (int i = 0; i < misaligned.size(); i++) {
            RackPosition position = misaligned.get(i);
            packed[i * INTS_PER_POSITION] = position.x();
            packed[i * INTS_PER_POSITION + 1] = position.y();
            packed[i * INTS_PER_POSITION + 2] = position.side().ordinal();
            branches[i] = position.branch();
            anyBranch |= position.branch() != RackPosition.FIRST_BRANCH;
        }
        tag.putIntArray(MISALIGNED_TAG, packed);
        if (anyBranch)
            tag.putIntArray(MISALIGNED_BRANCHES_TAG, branches);
    }

    private static CompoundTag writeRecord(LocationRecord record, StockView<ItemKey, RackPosition> stock,
                                           HolderLookup.Provider registries) {
        CompoundTag entry = new CompoundTag();
        entry.putInt(X, record.x());
        entry.putInt(Y, record.y());
        entry.putString(SIDE, String.valueOf(record.side().letter()));
        if (record.branch() != RackPosition.FIRST_BRANCH)
            entry.putInt(BRANCH, record.branch());
        entry.putString(KIND, record.kind().name());
        if (record.kind() != LocationKind.STORAGE)
            return entry;
        ListTag items = new ListTag();
        for (Map.Entry<ItemKey, Long> count : stock.countsAt(record.position()).entrySet()) {
            if (count.getValue() <= 0)
                continue;
            Tag keyTag = count.getKey().save(registries);
            if (keyTag instanceof CompoundTag compound && compound.isEmpty())
                continue; // unencodable key (already logged by ItemKey); the next snapshot counts it again
            CompoundTag item = new CompoundTag();
            item.put(ITEM, keyTag);
            item.putLong(COUNT, count.getValue());
            items.add(item);
        }
        entry.put(STOCK, items);
        return entry;
    }

    static SavedLocations readLocations(CompoundTag tag, HolderLookup.Provider registries) {
        List<LocationRecord> records = new ArrayList<>();
        Map<RackPosition, Map<ItemKey, Long>> stock = new HashMap<>();
        ListTag list = tag.getList(LOCATIONS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                Optional<LocationRecord> record = readRecord(entry);
                if (record.isEmpty())
                    continue;
                records.add(record.get());
                if (record.get().kind() == LocationKind.STORAGE)
                    stock.put(record.get().position(), readStock(entry.getList(STOCK, Tag.TAG_COMPOUND), registries));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable warehouse location {}", entry, e);
            }
        }

        List<RackPosition> misaligned = new ArrayList<>();
        int[] packed = tag.getIntArray(MISALIGNED_TAG);
        int[] branches = tag.getIntArray(MISALIGNED_BRANCHES_TAG);
        // A branch array that does not line up with the positions is ignored, so a truncated save loses the branches
        // rather than attaching them to the wrong positions; the next probe restores them.
        boolean useBranches = branches.length == packed.length / INTS_PER_POSITION;
        for (int i = 0; i + INTS_PER_POSITION <= packed.length; i += INTS_PER_POSITION) {
            int sideOrdinal = packed[i + 2];
            int branch = useBranches ? branches[i / INTS_PER_POSITION] : RackPosition.FIRST_BRANCH;
            if (sideOrdinal >= 0 && sideOrdinal < SIDES.length)
                rackPosition(branch, packed[i], packed[i + 1], SIDES[sideOrdinal]).ifPresent(misaligned::add);
        }
        return new SavedLocations(records, misaligned, stock);
    }

    static void writeRequests(CompoundTag tag, List<RetrievalRequest<ItemKey, BlockPos>> requests, BlockPos controller,
                              HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (RetrievalRequest<ItemKey, BlockPos> request : requests) {
            try {
                Tag keyTag = request.key().save(registries);
                if (keyTag instanceof CompoundTag compound && compound.isEmpty())
                    continue; // unencodable key (already logged by ItemKey); the request is lost, no items are
                CompoundTag entry = new CompoundTag();
                entry.putUUID(ID, request.id());
                entry.put(ITEM, keyTag);
                entry.putInt(REQUESTED, request.requested());
                entry.putInt(REMAINING, request.remaining());
                BlockPos offset = request.destination().subtract(controller);
                entry.putIntArray(DESTINATION, new int[] {offset.getX(), offset.getY(), offset.getZ()});
                if (request.kind() != RequestKind.STOCK)
                    entry.putString(REQUEST_KIND, request.kind().name());
                list.add(entry);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save retrieval request {}", request, e);
            }
        }
        tag.put(REQUESTS_TAG, list);
    }

    /** Requests in saved order; entries without id, item, destination or remaining amount are skipped. */
    static List<RetrievalRequest<ItemKey, BlockPos>> readRequests(CompoundTag tag, BlockPos controller,
                                                                  HolderLookup.Provider registries) {
        List<RetrievalRequest<ItemKey, BlockPos>> requests = new ArrayList<>();
        ListTag list = tag.getList(REQUESTS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                int requested = entry.getInt(REQUESTED);
                int remaining = Math.min(entry.getInt(REMAINING), requested);
                int[] offset = entry.getIntArray(DESTINATION);
                if (!entry.hasUUID(ID) || requested < 1 || remaining < 1 || offset.length != OFFSET_INTS)
                    continue;
                Optional<ItemKey> key = ItemKey.load(registries, entry.get(ITEM));
                if (key.isEmpty())
                    continue;
                // An unknown kind (a newer save) is skipped rather than read as a stock request: serving it out of the
                // racks would hand out filled containers nobody promised.
                Optional<RequestKind> kind = entry.contains(REQUEST_KIND, Tag.TAG_STRING)
                        ? RequestKind.byName(entry.getString(REQUEST_KIND)) : Optional.of(RequestKind.STOCK);
                if (kind.isEmpty())
                    continue;
                requests.add(new RetrievalRequest<>(entry.getUUID(ID), key.get(), requested, remaining,
                        controller.offset(offset[0], offset[1], offset[2]), kind.get()));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable retrieval request {}", entry, e);
            }
        }
        return requests;
    }

    /**
     * NBT form of the production orders ({@code docs/warehouse-system.md} §3.5):
     * <pre>
     * ProductionOrders: [ { Id: UUID, Station: {X, Y, Side, B?}, Result: &lt;ItemKey&gt;, ResultAmount: int,
     *                       State: "WAITING_FOR_RESULT", Produced: long, StockSeen: long, Request?: UUID,
     *                       Promised: long, Restock?: boolean, Parent?: UUID,
     *                       Lines: [ { Id: UUID, Item: &lt;ItemKey&gt;, Required: int, Delivered: int, Credited?: int } ] } ]
     * </pre>
     * <b>The deadline is deliberately not saved.</b> A world that was closed for an hour would otherwise time out
     * every order the moment it loads; a restored order starts its timeout over instead
     * ({@code ProductionOrders#restartDeadlines}). Writing never throws (an order that fails is skipped and logged).
     * <p>
     * <b>A production plan is saved as one optional field per order</b> (M20, ADR-032): {@code Parent} is the
     * ingredient line of the order this one is a step for, and it is written only when there is one — so an order saved
     * before M20 reads back as exactly what it was, a plain single-level order, with no migration and nothing that can
     * throw. Everything else about a plan (its root, its depth, which step is working) is derived from those links
     * when it is asked for, so no two saved numbers can disagree. A save whose links are broken — truncated at
     * {@value #MAX_SAVED_ORDERS} entries, or edited — is repaired once after the restore by
     * {@code ProductionOrders#validatePlans}, which is what guarantees that no step is ever left waiting for a parent
     * that does not exist.
     */
    static void writeProductionOrders(CompoundTag tag, List<ProductionOrder<ItemKey, RackPosition>> orders,
                                      HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            try {
                // A fluid order (issue #82, ADR-096 D4) writes its fluid instead of a Result: an older build, which
                // requires a Result, drops it cleanly rather than reading millibuckets as items.
                Tag resultTag = order.makesFluid() ? null : order.result().save(registries);
                if (resultTag instanceof CompoundTag compound && compound.isEmpty())
                    continue; // unencodable key (already logged by ItemKey); the order is lost, no items are
                ListTag lines = new ListTag();
                boolean complete = true;
                for (SupplyLine<ItemKey> line : order.lines()) {
                    Tag keyTag = line.key().save(registries);
                    if (keyTag instanceof CompoundTag compound && compound.isEmpty()) {
                        complete = false;
                        break;
                    }
                    CompoundTag lineTag = new CompoundTag();
                    lineTag.putUUID(ID, line.id());
                    lineTag.put(ITEM, keyTag);
                    lineTag.putInt(REQUIRED, line.required());
                    lineTag.putInt(DELIVERED, line.delivered());
                    // Only on a line that pays a filter cell (ADR-082), so every other line saves what it always did.
                    if (line.choice().isPresent()) {
                        Tag choiceTag = line.choice().get().save(registries);
                        if (!(choiceTag instanceof CompoundTag compound && compound.isEmpty()))
                            lineTag.put(CHOICE, choiceTag);
                    }
                    // Only on a fluid line (issue #55, ADR-089), so every other line saves what it always did. An older
                    // build ignores it and reads the line as an item line of the filled container (documented).
                    line.fluid().ifPresent(fluid -> lineTag.putString(FLUID, fluid));
                    // Only on a tank line (issue #70, ADR-093): every bucket line and every older save reads back as
                    // BUCKET, so a line never changes its route after it was created.
                    if (line.isTank())
                        lineTag.putString(ROUTE, FluidRoute.TANK.name());
                    // Only where residue was credited (issue #72); an older save reads back as "all of it by crane".
                    if (line.credited() > 0)
                        lineTag.putInt(CREDITED, line.credited());
                    lines.add(lineTag);
                }
                if (!complete || lines.isEmpty())
                    continue;
                CompoundTag entry = new CompoundTag();
                entry.putUUID(ID, order.id());
                entry.put(STATION, writeRack(order.station()));
                if (resultTag != null)
                    entry.put(RESULT, resultTag);
                order.resultFluid().ifPresent(fluid -> entry.putString(RESULT_FLUID, fluid));
                entry.putInt(RESULT_AMOUNT, order.resultAmount());
                entry.putString(STATE, order.state().name());
                entry.putLong(PRODUCED, order.produced());
                entry.putLong(STOCK_SEEN, order.resultStockSeen());
                entry.putLong(PROMISED, order.promisedToRequest());
                order.backingRequest().ifPresent(id -> entry.putUUID(REQUEST, id));
                // Only for the automatic orders, so a save from before M15 part 2 — and every ordinary order —
                // reads back as "a request asked for this", which is what it was.
                if (order.isRestock())
                    entry.putBoolean(RESTOCK, true);
                // Only for a step of a plan, for the same reason: every order that is not one saves exactly what it
                // always saved (M20).
                order.parentLine().ifPresent(parent -> entry.putUUID(PARENT, parent));
                // Only for a Recipe Selector order (ADR-085, design §5.4): every other order saves what it always saved,
                // and an older save reads back as "not bound".
                if (order.selectorBound()) {
                    entry.putInt(SELECTOR_RUNS, order.selectorRuns());
                    order.selectorReturn().ifPresent(input -> entry.put(SELECTOR_RETURN, writeRack(input)));
                }
                entry.put(LINES, lines);
                list.add(entry);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save production order {}", order.id(), e);
            }
        }
        tag.put(PRODUCTION_ORDERS_TAG, list);
    }

    /**
     * Production orders in saved order. Reading never throws and skips invalid entries; the deadline of every restored
     * order is 0 and is set by the controller on its next tick ({@link #writeProductionOrders}).
     */
    static List<ProductionOrder<ItemKey, RackPosition>> readProductionOrders(CompoundTag tag,
                                                                             HolderLookup.Provider registries) {
        List<ProductionOrder<ItemKey, RackPosition>> orders = new ArrayList<>();
        ListTag list = tag.getList(PRODUCTION_ORDERS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && orders.size() < MAX_SAVED_ORDERS; i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                readProductionOrder(entry, registries).ifPresent(orders::add);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable production order {}", entry, e);
            }
        }
        return orders;
    }

    private static Optional<ProductionOrder<ItemKey, RackPosition>> readProductionOrder(CompoundTag entry,
                                                                                        HolderLookup.Provider registries) {
        int resultAmount = entry.getInt(RESULT_AMOUNT);
        Optional<RackPosition> station = readRack(entry.getCompound(STATION));
        // A fluid order (issue #82) names its fluid and has no Result. An id this installation does not know is kept:
        // no intake ever collects it, and the order ends by its timeout, never by a crash.
        Optional<String> resultFluid = entry.contains(RESULT_FLUID, Tag.TAG_STRING)
                ? Optional.of(entry.getString(RESULT_FLUID)).filter(id -> !id.isBlank()) : Optional.empty();
        Optional<ItemKey> result = resultFluid.isPresent() ? Optional.empty()
                : ItemKey.load(registries, entry.get(RESULT));
        if (!entry.hasUUID(ID) || station.isEmpty() || result.isEmpty() && resultFluid.isEmpty() || resultAmount < 1)
            return Optional.empty();
        List<SupplyLine<ItemKey>> lines = new ArrayList<>();
        ListTag lineTags = entry.getList(LINES, Tag.TAG_COMPOUND);
        // Up to one line per kind that pays a filter cell (ADR-082); a save from before it holds at most nine.
        for (int i = 0; i < lineTags.size() && lines.size() < ProductionOrder.MAX_LINES; i++) {
            CompoundTag lineTag = lineTags.getCompound(i);
            int required = lineTag.getInt(REQUIRED);
            Optional<ItemKey> key = ItemKey.load(registries, lineTag.get(ITEM));
            // A fluid line whose container cannot be read (its mod was removed) can never be supplied, and an order that
            // lost one would hand the machine its items without its fluid: the whole order is skipped (issue #55).
            if (key.isEmpty() && lineTag.contains(FLUID, Tag.TAG_STRING))
                return Optional.empty();
            if (!lineTag.hasUUID(ID) || key.isEmpty() || required < 1)
                continue;
            int delivered = Mth.clamp(lineTag.getInt(DELIVERED), 0, required);
            // No choice means an exact ingredient, which is every line saved before ADR-082.
            Optional<ItemKey> choice = lineTag.contains(CHOICE) ? ItemKey.load(registries, lineTag.get(CHOICE))
                    : Optional.empty();
            // No Fluid means an item line, which is every line saved before ADR-089. An id the registry does not know
            // stays as it is: the line is never supplied and the order ends by its timeout, never by a crash.
            Optional<String> fluid = lineTag.contains(FLUID, Tag.TAG_STRING)
                    ? Optional.of(lineTag.getString(FLUID)).filter(id -> !id.isBlank()) : Optional.empty();
            // A route only for a fluid line; a missing or unknown one is the bucket route of every older save.
            FluidRoute route = fluid.isPresent() && lineTag.contains(ROUTE, Tag.TAG_STRING)
                    ? FluidRoute.byName(lineTag.getString(ROUTE)).orElse(FluidRoute.BUCKET) : FluidRoute.BUCKET;
            lines.add(new SupplyLine<>(lineTag.getUUID(ID), key.get(), required, delivered, choice, fluid, route,
                    route == FluidRoute.TANK ? Mth.clamp(lineTag.getInt(CREDITED), 0, delivered) : 0));
        }
        if (lines.isEmpty())
            return Optional.empty(); // an order without ingredients could never finish and promises nothing
        ProductionOrderState state = ProductionOrderState.byName(entry.getString(STATE))
                .orElse(ProductionOrderState.WAITING_FOR_INGREDIENTS);
        Optional<UUID> request = entry.hasUUID(REQUEST) ? Optional.of(entry.getUUID(REQUEST)) : Optional.empty();
        // A save written before the promise was recorded has no entry. Such an order gave its request the whole run
        // back, so reading the full result amount is what keeps an old save behaving exactly as it did; every order
        // written from now on carries the real promise (ProductionOrder#promisedToRequest).
        long promised = entry.contains(PROMISED, Tag.TAG_LONG) ? entry.getLong(PROMISED) : resultAmount;
        // No Parent means "not a step", which is what every save before M20 says and what every plain order says now.
        // A Parent that names no line of any restored order is not repaired here: reading stays a pure decode, and
        // ProductionOrders#validatePlans ends such a step once, after the whole list is back.
        Optional<UUID> parent = entry.hasUUID(PARENT) ? Optional.of(entry.getUUID(PARENT)) : Optional.empty();
        // No SelectorRuns means "not bound to a Recipe Selector", which is what every save before ADR-085 says. A bound
        // order without a readable return input waits for one, as it did before the input was bound.
        int selectorRuns = Math.max(0, entry.getInt(SELECTOR_RUNS));
        Optional<RackPosition> selectorReturn = entry.contains(SELECTOR_RETURN, Tag.TAG_COMPOUND)
                ? readRack(entry.getCompound(SELECTOR_RETURN)) : Optional.empty();
        return Optional.of(new ProductionOrder<ItemKey, RackPosition>(entry.getUUID(ID), station.get(),
                result.orElse(null), resultAmount, lines, state, 0L, Math.max(0L, entry.getLong(PRODUCED)),
                Math.max(0L, entry.getLong(STOCK_SEEN)), request, promised, entry.getBoolean(RESTOCK), parent,
                selectorReturn, selectorRuns, resultFluid));
    }

    /**
     * Writes the controller's copy of the stock rules of its aisle's keepers, keeper by keeper in aisle order. A
     * keeper with no rule at all is left out, so an aisle without rules saves one empty list. Never throws.
     */
    static void writeStockRules(CompoundTag tag, Map<RackPosition, List<KeeperRule>> perKeeper,
                                HolderLookup.Provider registries) {
        ListTag keepers = new ListTag();
        for (Map.Entry<RackPosition, List<KeeperRule>> entry : perKeeper.entrySet()) {
            if (entry.getValue().isEmpty())
                continue;
            try {
                ListTag rules = new ListTag();
                for (KeeperRule row : entry.getValue()) {
                    StockRule<ItemKey> rule = row.rule();
                    Tag keyTag = rule.key().save(registries);
                    if (keyTag instanceof CompoundTag compound && compound.isEmpty())
                        continue; // unencodable key, already logged by ItemKey
                    CompoundTag ruleTag = new CompoundTag();
                    ruleTag.put(ITEM, keyTag);
                    ruleTag.putLong(MINIMUM, rule.minimum());
                    ruleTag.putLong(MAXIMUM, rule.maximum());
                    ruleTag.putLong(RESERVE, rule.reserve());
                    // Only a fluid rule (M31) or a package rule (issue #40) says so: an item rule saves exactly what it
                    // saved before.
                    if (row.unit() != RuleUnit.ITEMS)
                        ruleTag.putString(UNIT, row.unit().savedName());
                    rules.add(ruleTag);
                }
                if (rules.isEmpty())
                    continue;
                CompoundTag keeperTag = writeRack(entry.getKey());
                keeperTag.put(RULES, rules);
                keepers.add(keeperTag);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save the stock rules of the keeper at {}", entry.getKey(), e);
            }
        }
        tag.put(STOCK_RULES_TAG, keepers);
    }

    /**
     * Reads the stock rules written by {@link #writeStockRules}. Never throws; an entry whose rack position or whose
     * item cannot be read is skipped, and every number is clamped by {@link StockRule} itself. Bounded by
     * {@value #MAX_SAVED_KEEPERS} keepers and {@code StockRules.MAX_RULES} rules per keeper, so crafted save data
     * cannot make the copy unbounded. A rule without a {@code Unit} is an item rule, which is what every rule written
     * before M31 is — a lava bucket rule included; {@code "packages"} is a package rule (issue #40).
     */
    static Map<RackPosition, List<KeeperRule>> readStockRules(CompoundTag tag, HolderLookup.Provider registries) {
        Map<RackPosition, List<KeeperRule>> perKeeper = new LinkedHashMap<>();
        ListTag keepers = tag.getList(STOCK_RULES_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < keepers.size() && i < MAX_SAVED_KEEPERS; i++) {
            CompoundTag keeperTag = keepers.getCompound(i);
            try {
                Optional<RackPosition> rack = readRack(keeperTag);
                if (rack.isEmpty())
                    continue;
                ListTag rules = keeperTag.getList(RULES, Tag.TAG_COMPOUND);
                List<KeeperRule> read = new ArrayList<>(Math.min(rules.size(), StockRules.MAX_RULES));
                for (int r = 0; r < rules.size() && r < StockRules.MAX_RULES; r++) {
                    CompoundTag ruleTag = rules.getCompound(r);
                    ItemKey.load(registries, ruleTag.get(ITEM)).ifPresent(key -> read.add(new KeeperRule(
                            new StockRule<>(key, ruleTag.getLong(MINIMUM), ruleTag.getLong(MAXIMUM),
                                    ruleTag.getLong(RESERVE)), RuleUnit.byName(ruleTag.getString(UNIT)))));
                }
                if (!read.isEmpty())
                    perKeeper.put(rack.get(), List.copyOf(read));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable stock rules {}", keeperTag, e);
            }
        }
        return perKeeper;
    }

    /**
     * Writes the Recipe Selector holds that wait for their station to load (ADR-085, I5):
     * {@code SelectorHolds: [ { Station: <rack>, Hold: <SelectorHold> } ]}, and nothing at all while there is none, so
     * every other controller saves what it did. Never throws; an entry that cannot be written is skipped.
     */
    static void writeSelectorHolds(CompoundTag tag, Map<RackPosition, SelectorHold> holds,
                                   HolderLookup.Provider registries) {
        if (holds.isEmpty())
            return;
        ListTag list = new ListTag();
        for (Map.Entry<RackPosition, SelectorHold> entry : holds.entrySet()) {
            if (list.size() >= MAX_SAVED_HOLDS)
                break;
            try {
                CompoundTag holdTag = new CompoundTag();
                holdTag.put(STATION, writeRack(entry.getKey()));
                holdTag.put(HOLD, entry.getValue().save(registries));
                list.add(holdTag);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save the Recipe Selector hold of the station at {}", entry.getKey(), e);
            }
        }
        tag.put(SELECTOR_HOLDS_TAG, list);
    }

    /**
     * Reads the holds written by {@link #writeSelectorHolds}. Never throws; an entry whose station or hold cannot be
     * read is skipped ({@link SelectorHold#load} already reads what it can as a hold), bounded by
     * {@value #MAX_SAVED_HOLDS}.
     */
    static Map<RackPosition, SelectorHold> readSelectorHolds(CompoundTag tag, HolderLookup.Provider registries) {
        Map<RackPosition, SelectorHold> holds = new LinkedHashMap<>();
        ListTag list = tag.getList(SELECTOR_HOLDS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && holds.size() < MAX_SAVED_HOLDS; i++) {
            CompoundTag holdTag = list.getCompound(i);
            try {
                Optional<RackPosition> station = readRack(holdTag.getCompound(STATION));
                Optional<SelectorHold> hold = SelectorHold.load(holdTag.getCompound(HOLD), registries);
                if (station.isPresent() && hold.isPresent())
                    holds.putIfAbsent(station.get(), hold.get());
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable Recipe Selector hold {}", holdTag, e);
            }
        }
        return holds;
    }

    /**
     * Writes what was last seen of each Recipe Selector station (ADR-085, I7):
     * {@code SelectorLastSeen: [ { Station: <rack>, Return: <rack>?, Selection: <ItemKey>?, FluidReturn: <rack>?,
     * SelectionFluid: <fluid id>? } ]},
     * and nothing at all while there is none. Never throws; an entry that cannot be written is skipped, and an
     * unencodable selection is left out (the return input then stores nothing until the station is seen again, the safe direction).
     */
    static void writeSelectorLastSeen(CompoundTag tag, Map<RackPosition, SelectorStations.LastSeen> seen,
                                      HolderLookup.Provider registries) {
        if (seen.isEmpty())
            return;
        ListTag list = new ListTag();
        for (Map.Entry<RackPosition, SelectorStations.LastSeen> entry : seen.entrySet()) {
            if (list.size() >= MAX_SAVED_HOLDS)
                break;
            try {
                CompoundTag seenTag = new CompoundTag();
                seenTag.put(STATION, writeRack(entry.getKey()));
                entry.getValue().returnRack().ifPresent(rack -> seenTag.put(RETURN_INPUT, writeRack(rack)));
                entry.getValue().fluidReturnRack().ifPresent(rack -> seenTag.put(FLUID_RETURN, writeRack(rack)));
                entry.getValue().selection().ifPresent(key -> {
                    Tag keyTag = key.save(registries);
                    if (!(keyTag instanceof CompoundTag compound && compound.isEmpty())) {
                        seenTag.put(SELECTION, keyTag);
                        entry.getValue().selectionFluid().ifPresent(fluid -> seenTag.putString(SELECTION_FLUID, fluid));
                    }
                });
                list.add(seenTag);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save what was last seen of the Recipe Selector station at {}",
                        entry.getKey(), e);
            }
        }
        tag.put(SELECTOR_LAST_SEEN_TAG, list);
    }

    /**
     * Reads what {@link #writeSelectorLastSeen} wrote. Never throws; an entry whose station cannot be read is skipped,
     * bounded by {@value #MAX_SAVED_HOLDS}.
     */
    static Map<RackPosition, SelectorStations.LastSeen> readSelectorLastSeen(CompoundTag tag,
                                                                             HolderLookup.Provider registries) {
        Map<RackPosition, SelectorStations.LastSeen> seen = new LinkedHashMap<>();
        ListTag list = tag.getList(SELECTOR_LAST_SEEN_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && seen.size() < MAX_SAVED_HOLDS; i++) {
            CompoundTag seenTag = list.getCompound(i);
            try {
                Optional<RackPosition> station = readRack(seenTag.getCompound(STATION));
                if (station.isEmpty())
                    continue;
                Optional<RackPosition> returnRack = seenTag.contains(RETURN_INPUT, Tag.TAG_COMPOUND)
                        ? readRack(seenTag.getCompound(RETURN_INPUT)) : Optional.empty();
                Optional<ItemKey> selection = seenTag.contains(SELECTION)
                        ? ItemKey.load(registries, seenTag.get(SELECTION)) : Optional.empty();
                Optional<RackPosition> fluidReturn = seenTag.contains(FLUID_RETURN, Tag.TAG_COMPOUND)
                        ? readRack(seenTag.getCompound(FLUID_RETURN)) : Optional.empty();
                Optional<String> selectionFluid = seenTag.contains(SELECTION_FLUID, Tag.TAG_STRING)
                        ? Optional.of(seenTag.getString(SELECTION_FLUID))
                                .filter(id -> !id.isBlank() && id.length() <= FluidCell.MAX_ID_LENGTH)
                        : Optional.empty();
                seen.putIfAbsent(station.get(), new SelectorStations.LastSeen(returnRack, selection, fluidReturn,
                        selectionFluid));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable Recipe Selector station memory {}", seenTag, e);
            }
        }
        return seen;
    }

    /**
     * Writes the rules the <b>safety stop</b> is holding (M15 part 2, issue #3):
     * {@code StockPauses: [ { Item: <ItemKey>, Cause: "TIMED_OUT", Unrecovered: long } ]}.
     * <p>
     * A pause is saved with the controller for the same reason the rule copy is: it is the one thing that must be
     * known <b>before</b> the first evaluation after a world load, or a restart would quietly resume ordering into a
     * machine that already swallowed a batch. Never throws; an unencodable item is skipped, and losing a pause that
     * way is the safe direction only because the very next lost batch pauses the rule again.
     */
    static void writeStockPauses(CompoundTag tag, Map<ItemKey, StockRulePause> pauses,
                                 HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<ItemKey, StockRulePause> entry : pauses.entrySet()) {
            try {
                Tag keyTag = entry.getKey().save(registries);
                if (keyTag instanceof CompoundTag compound && compound.isEmpty())
                    continue; // unencodable key, already logged by ItemKey
                CompoundTag pauseTag = new CompoundTag();
                pauseTag.put(ITEM, keyTag);
                pauseTag.putString(CAUSE, entry.getValue().cause().name());
                pauseTag.putLong(UNRECOVERED, entry.getValue().unrecovered());
                list.add(pauseTag);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save the stock rule pause of {}", entry.getKey(), e);
            }
        }
        tag.put(STOCK_PAUSES_TAG, list);
    }

    /**
     * Reads the pauses written by {@link #writeStockPauses}, in saved order. Never throws; an entry whose item cannot
     * be read is skipped, an unknown cause reads as {@link StockRulePause.Cause#TIMED_OUT} (a pause whose reason is
     * unreadable is still a pause), and the list is bounded by {@code StockRules.MAX_RULES}, because at most one rule
     * governs an item.
     */
    static Map<ItemKey, StockRulePause> readStockPauses(CompoundTag tag, HolderLookup.Provider registries) {
        Map<ItemKey, StockRulePause> pauses = new LinkedHashMap<>();
        ListTag list = tag.getList(STOCK_PAUSES_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && pauses.size() < StockRules.MAX_RULES; i++) {
            CompoundTag pauseTag = list.getCompound(i);
            try {
                ItemKey.load(registries, pauseTag.get(ITEM)).ifPresent(key -> pauses.put(key,
                        new StockRulePause(StockRulePause.Cause.byName(pauseTag.getString(CAUSE))
                                .orElse(StockRulePause.Cause.TIMED_OUT), pauseTag.getLong(UNRECOVERED))));
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable stock rule pause {}", pauseTag, e);
            }
        }
        return pauses;
    }

    /**
     * Writes the fluids' own safety stop (issue #82, ADR-096 P4):
     * {@code FluidPauses: [ { Fluid: "<id>", Cause: "TIMED_OUT", Unrecovered: long } ]}, and nothing at all while there
     * is none, so every other controller saves what it did. Never throws.
     */
    static void writeFluidPauses(CompoundTag tag, Map<String, StockRulePause> pauses) {
        if (pauses.isEmpty())
            return;
        ListTag list = new ListTag();
        for (Map.Entry<String, StockRulePause> entry : pauses.entrySet()) {
            CompoundTag pauseTag = new CompoundTag();
            pauseTag.putString(FLUID, entry.getKey());
            pauseTag.putString(CAUSE, entry.getValue().cause().name());
            pauseTag.putLong(UNRECOVERED, entry.getValue().unrecovered());
            list.add(pauseTag);
        }
        tag.put(FLUID_PAUSES_TAG, list);
    }

    /**
     * Reads the pauses written by {@link #writeFluidPauses}, in saved order. Never throws; a blank fluid is skipped, an
     * unknown cause reads as {@link StockRulePause.Cause#TIMED_OUT}, and the list is bounded by
     * {@code StockRules.MAX_RULES}.
     */
    static Map<String, StockRulePause> readFluidPauses(CompoundTag tag) {
        Map<String, StockRulePause> pauses = new LinkedHashMap<>();
        ListTag list = tag.getList(FLUID_PAUSES_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && pauses.size() < StockRules.MAX_RULES; i++) {
            CompoundTag pauseTag = list.getCompound(i);
            String fluid = pauseTag.getString(FLUID);
            if (fluid.isBlank() || fluid.length() > FluidCell.MAX_ID_LENGTH)
                continue;
            pauses.put(fluid, new StockRulePause(StockRulePause.Cause.byName(pauseTag.getString(CAUSE))
                    .orElse(StockRulePause.Cause.TIMED_OUT), pauseTag.getLong(UNRECOVERED)));
        }
        return pauses;
    }

    /**
     * Writes the Warehouse Optimizer orders, oldest first, and <b>only</b> while there is one (issue #46, ADR-079), so a
     * warehouse nobody optimised saves exactly the tag it had before. An entry whose item cannot be encoded is left out,
     * and an order left without an entry with it; nothing is lost but the bookkeeping, because an order holds no item.
     * Never throws.
     */
    static void writeOptimizerOrders(CompoundTag tag, List<OptimizerOrder<ItemKey, RackPosition>> orders,
                                     HolderLookup.Provider registries) {
        if (orders.isEmpty())
            return;
        ListTag list = new ListTag();
        for (OptimizerOrder<ItemKey, RackPosition> order : orders) {
            try {
                ListTag entries = new ListTag();
                for (OptimizerOrder.Entry<ItemKey> entry : order.entries()) {
                    Tag keyTag = entry.key().save(registries);
                    if (keyTag instanceof CompoundTag compound && compound.isEmpty())
                        continue; // unencodable key (already logged by ItemKey)
                    CompoundTag entryTag = new CompoundTag();
                    entryTag.putUUID(ID, entry.id());
                    entryTag.put(ITEM, keyTag);
                    entryTag.putString(STATE, entry.state().name());
                    entryTag.putLong(MOVED, entry.moved());
                    entry.endReason().ifPresent(reason -> entryTag.putString(END_REASON, reason.name()));
                    entries.add(entryTag);
                }
                if (entries.isEmpty())
                    continue;
                ListTag inFlight = new ListTag();
                for (Map.Entry<UUID, UUID> trip : order.inFlight().entrySet()) {
                    CompoundTag tripTag = new CompoundTag();
                    tripTag.putUUID(TRIP_JOB, trip.getKey());
                    tripTag.putUUID(TRIP_ENTRY, trip.getValue());
                    inFlight.add(tripTag);
                }
                CompoundTag entry = new CompoundTag();
                entry.put(OPTIMIZER_RACK, writeRack(order.optimizer()));
                entry.putString(STATE, order.state().name());
                entry.putInt(TRIPS, order.tripsLeft());
                entry.putLong(MOVED, order.moved());
                entry.put(ENTRIES, entries);
                if (order.mode() == OptimizerOrder.Mode.MERGE)
                    entry.putString(ORDER_MODE, order.mode().name());
                if (!inFlight.isEmpty())
                    entry.put(IN_FLIGHT, inFlight);
                list.add(entry);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Could not save the optimizer order at {}", order.optimizer(), e);
            }
        }
        if (!list.isEmpty())
            tag.put(OPTIMIZER_ORDERS_TAG, list);
    }

    /**
     * The Warehouse Optimizer orders in saved order (issue #46). Reading never throws and skips invalid entries; at most
     * {@value OptimizerLimits#MAX_ORDERS} orders of at most {@value OptimizerLimits#MAX_ROWS} entries are read, and an
     * order without a readable entry is no order. Whether a running order still has anything to run is decided by
     * {@code OptimizerOrders#restore}, so reading stays a pure decode.
     */
    static List<OptimizerOrder<ItemKey, RackPosition>> readOptimizerOrders(CompoundTag tag,
                                                                           HolderLookup.Provider registries) {
        List<OptimizerOrder<ItemKey, RackPosition>> orders = new ArrayList<>();
        ListTag list = tag.getList(OPTIMIZER_ORDERS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && orders.size() < OptimizerLimits.MAX_ORDERS; i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                readOptimizerOrder(entry, registries).ifPresent(orders::add);
            } catch (RuntimeException e) {
                Wareworks.LOGGER.warn("Skipping unreadable optimizer order {}", entry, e);
            }
        }
        return orders;
    }

    private static Optional<OptimizerOrder<ItemKey, RackPosition>> readOptimizerOrder(CompoundTag entry,
                                                                                      HolderLookup.Provider registries) {
        Optional<RackPosition> rack = readRack(entry.getCompound(OPTIMIZER_RACK));
        Optional<OptimizerOrder.State> state = OptimizerOrder.State.byName(entry.getString(STATE));
        if (rack.isEmpty() || state.isEmpty())
            return Optional.empty();
        List<OptimizerOrder.Entry<ItemKey>> entries = new ArrayList<>();
        ListTag entryTags = entry.getList(ENTRIES, Tag.TAG_COMPOUND);
        for (int i = 0; i < entryTags.size() && entries.size() < OptimizerLimits.MAX_ROWS; i++) {
            CompoundTag entryTag = entryTags.getCompound(i);
            Optional<ItemKey> key = ItemKey.load(registries, entryTag.get(ITEM));
            Optional<OptimizerOrder.EntryState> entryState =
                    OptimizerOrder.EntryState.byName(entryTag.getString(STATE));
            if (!entryTag.hasUUID(ID) || key.isEmpty() || entryState.isEmpty())
                continue;
            // A reason this build does not know, or none (saved before issue #53), reads as none.
            RelocationReason reason = RelocationReason.byName(entryTag.getString(END_REASON)).orElse(null);
            entries.add(new OptimizerOrder.Entry<>(entryTag.getUUID(ID), key.get(), entryState.get(),
                    entryTag.getLong(MOVED), reason));
        }
        if (entries.isEmpty())
            return Optional.empty();
        Map<UUID, UUID> inFlight = new LinkedHashMap<>();
        ListTag trips = entry.getList(IN_FLIGHT, Tag.TAG_COMPOUND);
        for (int i = 0; i < trips.size() && inFlight.size() < OptimizerLimits.MAX_IN_FLIGHT; i++) {
            CompoundTag trip = trips.getCompound(i);
            if (trip.hasUUID(TRIP_JOB) && trip.hasUUID(TRIP_ENTRY))
                inFlight.put(trip.getUUID(TRIP_JOB), trip.getUUID(TRIP_ENTRY));
        }
        return Optional.of(new OptimizerOrder<>(rack.get(), state.get(), entries, entry.getInt(TRIPS),
                entry.getLong(MOVED), inFlight,
                OptimizerOrder.Mode.byName(entry.getString(ORDER_MODE)).orElse(OptimizerOrder.Mode.OPTIMISE)));
    }

    /**
     * Writes the chunk-hold give-up state, and <b>only</b> while it is set: an aisle that has not given up adds nothing
     * to the save, so the default server's controllers keep exactly the tag they had before M19.
     */
    static void writeChunkKeep(CompoundTag tag, boolean gaveUp, long workFingerprint) {
        if (!gaveUp)
            return;
        CompoundTag chunkKeep = new CompoundTag();
        chunkKeep.putBoolean(GAVE_UP, true);
        chunkKeep.putLong(WORK, workFingerprint);
        tag.put(CHUNK_KEEP_TAG, chunkKeep);
    }

    /**
     * Writes the cranes of a warehouse with several (issue #14, ADR-075 §13): per crane its dock (relative to the
     * controller), its number and dock site, the last pose and claim this controller knew of it, and the last job it
     * saw it carry. A ledger built after a load restores a crane whose chunk is not loaded from exactly this, as an
     * obstacle, and the reservations keep that crane's job, so no other crane is promised its stock or its request.
     * <b>Nothing at all</b> for a warehouse of one crane, which is every save up to 0.17.1.
     */
    static void writeCranes(CompoundTag tag, List<CraneMember> members, Map<BlockPos, CraneTraffic.Known> known,
            Map<BlockPos, TransportJob<ItemKey, RackPosition>> jobs, BlockPos controller,
            HolderLookup.Provider registries) {
        if (members.size() < 2)
            return;
        ListTag list = new ListTag();
        for (CraneMember member : members) {
            CompoundTag entry = new CompoundTag();
            entry.putInt(CRANE_NUMBER, member.number());
            entry.putIntArray(CRANE_DOCK, new int[] {member.dock().getX() - controller.getX(),
                    member.dock().getY() - controller.getY(), member.dock().getZ() - controller.getZ()});
            entry.putInt(CRANE_SITE_BRANCH, member.siteBranch());
            entry.putInt(CRANE_SITE_X, member.siteX());
            if (member.stranded())
                entry.putBoolean(CRANE_STRANDED, true);
            CraneTraffic.Known last = known.get(member.dock());
            if (last != null) {
                entry.putInt(CRANE_POSE_BRANCH, last.branch());
                entry.putDouble(CRANE_POSE_X, last.x());
                CompoundTag claim = new CompoundTag();
                last.claim().write(claim);
                if (!claim.isEmpty())
                    entry.put(CRANE_CLAIM, claim);
            }
            TransportJob<ItemKey, RackPosition> job = jobs.get(member.dock());
            if (job != null)
                StackerCraneBlockEntity.saveJob(job, registries).ifPresent(jobTag -> entry.put(CRANE_JOB, jobTag));
            list.add(entry);
        }
        tag.put(CRANES_TAG, list);
    }

    /**
     * Reads what {@link #writeCranes} wrote; {@link SavedCranes#NONE} when the tag is absent or does not describe a
     * warehouse of several cranes. Untrusted data: an entry that does not read is skipped, and the cranes are numbered
     * again in the order they were saved, so a hole can never become a crane number nobody has.
     */
    static SavedCranes readCranes(CompoundTag tag, BlockPos controller, HolderLookup.Provider registries) {
        if (!tag.contains(CRANES_TAG, Tag.TAG_LIST))
            return SavedCranes.NONE;
        ListTag list = tag.getList(CRANES_TAG, Tag.TAG_COMPOUND);
        List<CraneMember> members = new ArrayList<>();
        Map<BlockPos, CraneTraffic.Known> known = new HashMap<>();
        Map<BlockPos, TransportJob<ItemKey, RackPosition>> jobs = new HashMap<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int[] offset = entry.getIntArray(CRANE_DOCK);
            if (offset.length != DOCK_OFFSET_INTS)
                continue;
            BlockPos dock = controller.offset(offset[0], offset[1], offset[2]);
            int branch = entry.getInt(CRANE_SITE_BRANCH);
            int x = entry.getInt(CRANE_SITE_X);
            if (branch < RackPosition.FIRST_BRANCH || branch > RackPosition.MAX_BRANCH || x < 0
                    || x > AisleGeometry.MAX_LENGTH)
                continue;
            members.add(new CraneMember(members.size() + 1, dock, branch, x, entry.getBoolean(CRANE_STRANDED)));
            if (entry.contains(CRANE_POSE_X, Tag.TAG_DOUBLE)) {
                double poseX = entry.getDouble(CRANE_POSE_X);
                int poseBranch = entry.getInt(CRANE_POSE_BRANCH);
                if (Double.isFinite(poseX) && poseX >= 0.0 && poseX <= AisleGeometry.MAX_LENGTH
                        && poseBranch >= RackPosition.FIRST_BRANCH && poseBranch <= RackPosition.MAX_BRANCH)
                    known.put(dock, new CraneTraffic.Known(poseBranch, poseX,
                            CraneTrafficClaim.read(entry.getCompound(CRANE_CLAIM))));
            }
            if (entry.contains(CRANE_JOB, Tag.TAG_COMPOUND))
                StackerCraneBlockEntity.loadJob(entry.getCompound(CRANE_JOB), registries)
                        .ifPresent(job -> jobs.put(dock, job));
        }
        if (members.size() < 2)
            return SavedCranes.NONE;
        return new SavedCranes(members, known, jobs);
    }

    /** Reads what {@link #writeChunkKeep} wrote; {@link SavedChunkKeep#NONE} when the tag is absent. */
    static SavedChunkKeep readChunkKeep(CompoundTag tag) {
        if (!tag.contains(CHUNK_KEEP_TAG, Tag.TAG_COMPOUND))
            return SavedChunkKeep.NONE;
        CompoundTag chunkKeep = tag.getCompound(CHUNK_KEEP_TAG);
        if (!chunkKeep.getBoolean(GAVE_UP))
            return SavedChunkKeep.NONE;
        return new SavedChunkKeep(true, chunkKeep.getLong(WORK));
    }

    /**
     * NBT form of a rack position: {@code {X: int, Y: int, Side: "L"|"R", B?: int}}. {@code B} is the branch and is
     * <b>omitted when it is</b> {@link RackPosition#FIRST_BRANCH}.
     */
    private static CompoundTag writeRack(RackPosition rack) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(X, rack.x());
        tag.putInt(Y, rack.y());
        tag.putString(SIDE, String.valueOf(rack.side().letter()));
        if (rack.branch() != RackPosition.FIRST_BRANCH)
            tag.putInt(BRANCH, rack.branch());
        return tag;
    }

    /** Reads a rack position written by {@link #writeRack}; empty unless it lies within the address limits. */
    private static Optional<RackPosition> readRack(CompoundTag tag) {
        if (!tag.contains(X, Tag.TAG_INT) || !tag.contains(Y, Tag.TAG_INT))
            return Optional.empty();
        String sideText = tag.getString(SIDE);
        Optional<Side> side = sideText.length() == 1 ? Side.fromLetter(sideText.charAt(0)) : Optional.empty();
        return side.flatMap(value -> rackPosition(branchOf(tag), tag.getInt(X), tag.getInt(Y), value));
    }

    private static Optional<LocationRecord> readRecord(CompoundTag entry) {
        if (!entry.contains(X, Tag.TAG_INT) || !entry.contains(Y, Tag.TAG_INT))
            return Optional.empty();
        String sideText = entry.getString(SIDE);
        Optional<Side> side = sideText.length() == 1 ? Side.fromLetter(sideText.charAt(0)) : Optional.empty();
        Optional<LocationKind> kind = LocationKind.byName(entry.getString(KIND));
        if (side.isEmpty() || kind.isEmpty())
            return Optional.empty();
        return rackPosition(branchOf(entry), entry.getInt(X), entry.getInt(Y), side.get())
                .map(position -> new LocationRecord(position, kind.get()));
    }

    /** The saved branch of a rack position; an absent {@code B} is {@link RackPosition#FIRST_BRANCH}. */
    private static int branchOf(CompoundTag tag) {
        return tag.contains(BRANCH, Tag.TAG_INT) ? tag.getInt(BRANCH) : RackPosition.FIRST_BRANCH;
    }

    private static Optional<RackPosition> rackPosition(int branch, int x, int y, Side side) {
        if (x < 0 || x > AisleGeometry.MAX_LENGTH || y < 0 || y >= AisleGeometry.MAX_HEIGHT
                || branch < RackPosition.FIRST_BRANCH || branch > RackPosition.MAX_BRANCH)
            return Optional.empty();
        return Optional.of(new RackPosition(branch, x, y, side));
    }

    private static Map<ItemKey, Long> readStock(ListTag items, HolderLookup.Provider registries) {
        Map<ItemKey, Long> counts = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i);
            long count = item.getLong(COUNT);
            if (count <= 0)
                continue;
            ItemKey.load(registries, item.get(ITEM))
                    .ifPresent(key -> counts.merge(key, count, ControllerPersistence::saturatedAdd));
        }
        return counts;
    }

    /** Sum of two positive counts, capped at {@link Long#MAX_VALUE}. */
    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }
}
