package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SequencedMap;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.api.packager.InventoryIdentifier;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.crane.CraneGoggleInfo;
import dev.wareworks.content.crane.CraneMembership;
import dev.wareworks.content.crane.RailNetworkScan;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.head.InventoryGrabber;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidDemandStation;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.fluid.TankJobs;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.packagemode.PackageModeGate;
import dev.wareworks.content.packagemode.PackageRuleKeys;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.HomePointStatus;
import dev.wareworks.content.station.PackageHandover;
import dev.wareworks.content.selector.RecipeSlip;
import dev.wareworks.content.station.PatternFilterCells;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.SelectorHold;
import dev.wareworks.content.station.TerminalFluidOutcome;
import dev.wareworks.content.station.TerminalFluids;
import dev.wareworks.content.station.TerminalRequestOutcome;
import dev.wareworks.content.station.WarehouseHomePointBlockEntity;
import dev.wareworks.content.station.WarehouseInputBlockEntity;
import dev.wareworks.content.station.WarehouseOutputBlock;
import dev.wareworks.content.station.WarehouseOutputBlockEntity;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStationBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.BranchGeometry;
import dev.wareworks.core.address.Heading;
import dev.wareworks.core.address.NetworkGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.StorageAddress;
import dev.wareworks.core.crafting.CraftFetchQuestion;
import dev.wareworks.core.crane.AbortReason;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.crane.HomeReturn;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.inventory.LocationCount;
import dev.wareworks.core.inventory.SharedInventories;
import dev.wareworks.core.inventory.SnapshotQueue;
import dev.wareworks.core.inventory.StockIndex;
import dev.wareworks.core.inventory.StockView;
import dev.wareworks.core.job.FilterMatch;
import dev.wareworks.core.job.JobPlanner;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.PlannerInput;
import dev.wareworks.core.job.RelocationReason;
import dev.wareworks.core.job.RequestKind;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.job.RerouteTarget;
import dev.wareworks.core.job.Reservation;
import dev.wareworks.core.job.ReservationView;
import dev.wareworks.core.job.RetrievalRequest;
import dev.wareworks.core.job.TankTrip;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.optimizer.OptimizerOrder;
import dev.wareworks.core.optimizer.OptimizerOrders;
import dev.wareworks.core.optimizer.RelocationStock;
import dev.wareworks.core.port.FluidOutputNeed;
import dev.wareworks.core.port.PortDirection;
import dev.wareworks.core.port.PortRedstone;
import dev.wareworks.core.port.PortSettings;
import dev.wareworks.core.production.ChoiceAllocator;
import dev.wareworks.core.production.CrafterPatternCheck;
import dev.wareworks.core.production.FetchPreview;
import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.IngredientChoices;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.NodeLine;
import dev.wareworks.core.production.PlanBudget;
import dev.wareworks.core.production.PlanLimits;
import dev.wareworks.core.production.PackageModeDrain;
import dev.wareworks.core.production.PlanNode;
import dev.wareworks.core.production.PlanRefusal;
import dev.wareworks.core.production.ProduciblePlanner;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.ProductionOrders;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.production.ProductionPlan;
import dev.wareworks.core.production.ProductionPlanInput;
import dev.wareworks.core.production.ProductionPlanResult;
import dev.wareworks.core.production.ProductionPlanner;
import dev.wareworks.core.production.SequentialPlans;
import dev.wareworks.core.production.StationPattern;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.production.SelectorGate;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.core.stock.RestockDecision;
import dev.wareworks.core.stock.RestockLimits;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.RestockPass;
import dev.wareworks.core.stock.RestockRefusals;
import dev.wareworks.core.stock.RuleUnit;
import dev.wareworks.content.station.KeeperRule;
import dev.wareworks.core.stock.PackageRules;
import dev.wareworks.core.stock.PriorityBreakdown;
import dev.wareworks.core.stock.AwaitedItems;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.stock.StockAvailability;
import dev.wareworks.core.stock.StockLevels;
import dev.wareworks.core.stock.StockRule;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.core.stock.StockRuleStatus;
import dev.wareworks.core.stock.StockRules;
import dev.wareworks.core.terminal.ContainerPlan;
import dev.wareworks.core.terminal.FillTrips;
import dev.wareworks.core.terminal.FluidAcknowledgement;
import dev.wareworks.core.terminal.FluidQuestion;
import dev.wareworks.core.terminal.FluidRowState;
import dev.wareworks.core.terminal.ListLine;
import dev.wareworks.core.terminal.ListOrderConfirmation;
import dev.wareworks.core.terminal.RequestAcknowledgement;
import dev.wareworks.core.terminal.RequestConfirmation;
import dev.wareworks.core.terminal.RequestScope;
import dev.wareworks.core.traffic.DockSite;
import dev.wareworks.core.traffic.HomeAssignment;
import dev.wareworks.core.warehouse.AisleMembership;
import dev.wareworks.core.warehouse.AisleName;
import dev.wareworks.core.warehouse.AisleNames;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.core.warehouse.LocationRecord;
import dev.wareworks.core.warehouse.MembershipChanges;
import dev.wareworks.core.warehouse.NetworkStop;
import dev.wareworks.core.warehouse.RackProbe;
import dev.wareworks.core.warehouse.RailNetwork;
import dev.wareworks.core.warehouse.SnapshotCadence;
import dev.wareworks.util.CraneTrafficLang;
import dev.wareworks.util.GoggleObservers;
import dev.wareworks.util.Headings;
import dev.wareworks.util.LogThrottle;
import dev.wareworks.util.SyncThrottle;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Block entity of the warehouse controller: the logical state of one warehouse ({@code docs/warehouse-system.md}
 * §3.3-§8). It plans and counts, but never moves items.
 * <p>
 * <b>Layout.</b> The controller links to the stacker crane dock directly in front of it ({@code pos + FACING}) if that
 * dock faces the same direction, and builds a {@link WarehouseLayout} from the rail network that dock discovered: one
 * {@link BranchLayout} per straight aisle, the first of them at the dock under the controller's own aisle letter
 * ("Aisle" value box, A-Z) and every further one under the letter its line of rails has pinned ({@link BranchTable}).
 * A warehouse that never bends is a network of exactly one aisle, which is what every warehouse up to 0.5.0 is. The
 * layout is registered in the {@link WarehouseRegistry}. Re-linking runs on the next tick
 * after a hint (block update in front, dock geometry change, dock load or removal, own rotation) and at the latest every
 * {@code geometryRefreshTicks}; it costs one block entity lookup. While the dock position is not loaded, the known
 * layout is kept, and so are its aisles whenever a scan ran into a chunk that is not loaded. A changed dock position
 * or aisle direction rebuilds records, counts and requests from scratch; an aisle that moved its origin or turned
 * round has everything remapped through the world positions its labels stand for ({@code remapState}, ADR-033).
 * <p>
 * <b>Membership.</b> An {@link AisleMembership} of rack positions: members notify through the registry, which marks
 * only their position dirty; geometry changes mark all positions dirty. Dirty positions are probed on the next tick,
 * only in loaded chunks; records in unloaded chunks are kept.
 * <p>
 * <b>Stock.</b> A {@link StockIndex} over the storage locations, updated incrementally. Locations wait in a
 * {@link SnapshotQueue} and at most {@code maxSnapshotsPerTick} of them are read per tick: urgently when they join or
 * when their interface reports a content change ({@link WarehouseRegistry#contentChanged}), in the background when
 * their counts were restored from a save. On top, every {@code snapshotIntervalTicks} as many storage locations are
 * re-read round robin as {@link SnapshotCadence} asks for (inventories that change silently) — one up to about 1200
 * locations, which is every warehouse at the default aisle limits, and at most {@code maxSnapshotsPerTick} above that,
 * read directly rather than through the queue — and {@link #refreshLocation} re-reads one on demand (after every crane
 * transfer). Locations that read the same inventory (a double chest or a vault behind several interfaces, identified with
 * Create's {@link InventoryIdentifier}) are counted once, by one canonical location ({@link SharedInventories}).
 * <p>
 * <b>Requests.</b> A {@link RequestQueue} of retrieval requests (item key, amount, output station position), filled by
 * output stations through {@link #request}: the amount is clamped to the stock that is not promised yet
 * ({@link #availableStock}), the queue is capped at {@code maxOpenRequests} and at {@code maxOpenRequestsPerOutput} per
 * output. Requests whose output is gone are cancelled after every membership reconcile and every periodic re-link check
 * (a crane job serving one is cancelled too); losing the dock (or moving it) clears them.
 * <p>
 * <b>Dispatch (M3).</b> {@link CraneDispatch} plans a job for the linked crane every {@code dispatchIntervalTicks} while
 * the crane is idle, empty and powered, reserves it and assigns it; the crane reports picks, deliveries, reroutes,
 * completion and aborts back ({@code onCrane*}), which update the reservations, the request queue (only deliveries into
 * the request's output count) and the stock index of touched storage locations. Reservations are derived from the
 * crane's job, so a new or reloaded controller adopts the job of the crane in front of it.
 * <p>
 * <b>Per tick (server)</b>: at most a re-link check, the dirty probes, the bounded snapshot queue, the round-robin
 * snapshots {@link SnapshotCadence} asks for and a dispatch attempt; nothing else. The two snapshot budgets are
 * separate, so in the one tick per interval the round robin falls on, a warehouse of more than about 1200 locations may
 * read up to <b>twice</b> {@code maxSnapshotsPerTick} inventories — which is why that ceiling is the change queue's own
 * budget rather than a number of its own (M22).
 * <p>
 * <b>Persistence.</b> Layout, records, per-location stock counts and requests are saved ({@link ControllerPersistence});
 * the index is rebuilt from the counts on load, the membership is verified by a full scan on the first tick, the
 * restored counts are verified by background snapshots, and reservations are rebuilt from the crane's job. Goggle data is
 * a bounded {@link ControllerGoggleSummary}, refreshed and synced only while a player observes the controller
 * ({@link GoggleObservers}).
 */
public class WarehouseControllerBlockEntity extends SmartBlockEntity
        implements IHaveGoggleInformation, GoggleObservers.Observable {
    private static final String SUMMARY_TAG = "GoggleSummary";
    /** Minimum interval between two re-link checks, whatever the configured geometry refresh cadence. */
    private static final int MIN_RELINK_INTERVAL_TICKS = 1;
    /**
     * How long a finished production order stays visible before it is forgotten. A player has to be able to come back
     * and read that their order timed out; one that vanished the moment it failed would look like one that was never
     * placed ({@code docs/warehouse-system.md} §3.5).
     */
    private static final long FINISHED_ORDER_RETENTION_TICKS = 600;
    /**
     * How often a <b>holding</b> aisle re-decides its hold without an event (M19, issue #10). The hooks below drive every
     * real transition; this is the bounded safety net that makes the release independent of every one of them being
     * perfect, and it is what makes a changed server config, a freed level slot or a work change nobody hinted at take
     * effect. An aisle that holds nothing schedules no re-check at all.
     */
    private static final int CHUNK_KEEP_RECHECK_TICKS = 20;
    /** The footprint of an aisle that has none (no dock). */
    private static final int[] EMPTY_FOOTPRINT = new int[0];
    /**
     * Terminals of one warehouse that may work a clipboard order off at the same time (M23, issue #19). It bounds what
     * one controller's list walk can ever cost; a terminal beyond it simply waits for one of the others to finish, and
     * its order is untouched.
     */
    private static final int MAX_LIST_TERMINALS = 64;
    /**
     * How often the controller looks in on its list orders. Each order then decides for itself whether a top-up pass
     * is due ({@code ListOrder#due}, on {@code terminalListIntervalTicks}), so this is only the resolution at which a
     * freed buffer slot restarts a waiting list — not how often anything is measured.
     */
    private static final int LIST_WALK_INTERVAL_TICKS = 5;

    /**
     * "Aisle" value box. Assigned in {@link #addBehaviours}, which {@code SmartBlockEntity} calls from its constructor, so
     * this field must not have an initializer (it would reset the behaviour to {@code null}).
     */
    protected AisleLetterBehaviour aisleLetter;

    private final AisleMembership membership = new AisleMembership();
    /**
     * The warehouse's package doors as its terminals' screens list them (M27, issue #18, ADR-065 D9). Transient and
     * pulled: built only while a terminal screen of this warehouse is open, never saved.
     */
    private final DoorDirectory doors = new DoorDirectory(this);
    private final StockIndex<ItemKey, RackPosition> stock = new StockIndex<>(RackPosition.ORDER);
    /**
     * The <b>parallel</b> fluid stock index: fluid key → storage location → millibuckets (M30, issue #21, D10).
     * <p>
     * A second index and never a union key with {@link #stock}, for three reasons that each stand alone.
     * {@code StockView#totalItems()} and {@code distinctKeys()} feed the {@code ITEM_TYPES} and {@code TOTAL_ITEMS}
     * goggle lines and the display board's own rows, and summing millibuckets into an item count corrupts every one of
     * them. {@code countsAt(location)} is part of the controller's <b>save</b> format, so a union key would be a
     * migration for every existing world. And {@code locationsOf(key)} is {@link ItemKey}-typed end to end through
     * {@code PlannerInput}.
     * <p>
     * <b>Not saved</b>, unlike the item index, and that is a property of where fluid lives rather than an omission: a
     * fluid bay <b>is</b> its own tank ({@code StorageMember#attachedPos()} is the bay's own position), so its contents
     * are in its own block entity and cannot be read without it being loaded. There is nothing a save could add that
     * the first {@link #refreshLocation} of a loaded bay does not bring back, and every bay is read within one
     * snapshot cycle after a load. The item index is saved for the opposite reason: a chest can stay unloaded while the
     * interface in front of it is not.
     * <p>
     * It is written on exactly one path, {@link #refreshLocation}, and dropped with the location in
     * {@link #forgetStorageLocation} and {@link #clearAisleState}. A bay reports every change of its contents through
     * {@code WarehouseRegistry.contentChanged}, so the entry is normally one tick old.
     * <p>
     * It holds the warehouse's <b>fluid bays and nothing else</b>: a storage location that holds no fluid is removed
     * rather than kept with no counts, which is the other way round from {@link #stock}, where every storage location
     * stays indexed so that {@code occupiedLocations()} can compare the ones in use against the ones counted.
     */
    private final StockIndex<FluidKey, RackPosition> fluidStock = new StockIndex<>(RackPosition.ORDER);
    /** Storage locations waiting for a snapshot; not saved (rebuilt from the records on load). */
    private final SnapshotQueue<RackPosition> pendingSnapshots = new SnapshotQueue<>();
    /** Storage locations reading the same inventory; derived from snapshots, not saved. */
    private final SharedInventories<RackPosition, Object> sharedInventories = new SharedInventories<>();
    /** Open retrieval requests; destinations are world positions of output stations. Saved. */
    private final RequestQueue<ItemKey, BlockPos> requests = new RequestQueue<>(configuredMaxOpenRequests());
    /**
     * What a filled container key a fill request asks for is made of (M31, issue #21, ADR-073): measured on probes
     * once per key and remembered, bounded, never saved.
     */
    private final FillRecipes fillRecipes = new FillRecipes();
    /** Store filters of the storage locations, cached for planning; read from the interfaces, not saved. */
    private final AisleFilters filters = new AisleFilters();
    /**
     * The one-shot resolve {@link #storeFilterMatch} and {@link #storePriorityAt} share, held once instead of captured
     * per call: filter and priority of a never-read location come from the same lookup ({@link #readStoreSettingsAt}),
     * and {@link AisleFilters} never calls it once the cache is warm.
     */
    private final Function<RackPosition, Optional<AisleFilters.StoreSettings>> storeSettingsResolver =
            this::readStoreSettingsAt;
    /**
     * The commitment test {@link AisleFilters#match} applies to a location that holds one item type only (M28), held
     * once beside the resolver for the same reason: {@link #storeFilterMatch} runs per storage candidate per planning
     * run, and a warehouse without such a location never calls it at all.
     */
    private final BiPredicate<RackPosition, ItemKey> storeCommitment = this::committedTo;
    /** Port policies of the aisle's warehouse ports, cached for the continuous pass and for planning (M17); not saved. */
    private final AislePorts ports = new AislePorts();
    /**
     * What the inventories behind the aisle's <b>collecting</b> ports held at their last read (M18, issue #13); not saved.
     * Deliberately not part of the stock index: collected items are not stock until they are stored.
     */
    private final AisleCollections collections = new AisleCollections();
    /**
     * Collecting ports waiting for a read of their attached inventory; not saved. A second queue rather than entries in
     * {@link #pendingSnapshots}, because the two read different blocks and answer different questions — but both are
     * drained in one loop under the one shared {@code maxSnapshotsPerTick} budget, so the cost bound of §5 is unchanged.
     */
    private final SnapshotQueue<RackPosition> pendingCollections = new SnapshotQueue<>();
    /** The aisle's stock rules, copied from its warehouse stock keepers (M15, issue #3). <b>Saved</b>, see below. */
    private final AisleStockRules stockRules = new AisleStockRules();
    /** Package mode's rules (issue #40): the address of each stored box, read once per key. Not saved. */
    private final PackageRuleKeys.AddressMemo packageAddresses = new PackageRuleKeys.AddressMemo();
    /** Boxes in the racks per address, as of {@link #packageStoredRevision} of the stock index. Not saved. */
    private Map<String, Long> packageStoredByAddress = Map.of();
    private long packageStoredRevision = Long.MIN_VALUE;
    /**
     * Boxes waiting in this warehouse's inputs per address, as of {@link #packageWaitingRevision} of
     * {@code WarehouseInputBlockEntity#bufferRevision()}, and boxes carried in per address as of game tick
     * {@link #packageInboundTick}: an input asks the package rules' room on every insert attempt (once per slot of a
     * funnel, every tick for a box refused at a belt's end), and without these each attempt read every input's buffer
     * and walked the reservation ledger (review fix, 2026-11-22). Not saved.
     */
    /** Door deliveries of address orders no loaded terminal claimed yet (review fix). Not saved. */
    private final PendingDoorCredits pendingDoorCredits = new PendingDoorCredits();
    private Map<String, Long> packageWaitingByAddress = Map.of();
    private long packageWaitingRevision = Long.MIN_VALUE;
    private Map<String, Long> packageInboundByAddress = Map.of();
    private long packageInboundTick = Long.MIN_VALUE;
    /**
     * Package mode's drain ledger (issue #40, owner decision E2, review fix 2026-11-22): what each production order still
     * lets in loose, booked down by every loose item that left an input. Not saved; empty while package mode is off.
     */
    private final PackageModeDrain<ItemKey> packageDrain = new PackageModeDrain<>();
    /** The empty form of each filled container a production line delivered, read once per key. Not saved. */
    private final Map<ItemKey, Optional<ItemKey>> packageContainerReturns = new HashMap<>();
    /**
     * The rules the <b>safety stop</b> is holding, by item (M15 part 2, issue #3). At most one rule governs an item,
     * so the item is the rule's identity here, and a pause survives a rule being edited into another keeper row.
     * <p>
     * <b>Saved</b>, for the same reason the rule copy is: it has to be known before the first evaluation after a world
     * load, or a restart would quietly resume ordering into a machine that already swallowed a batch
     * ({@link StockRulePause}).
     */
    private final Map<ItemKey, StockRulePause> stockPauses = new LinkedHashMap<>();
    /**
     * The <b>safety stop of the fluids</b> this aisle makes (issue #82, ADR-096 P4), keyed by the fluid's registry id
     * and never by its filled bucket: an item stop of the bucket would also stop an item pattern whose result is that
     * filled bucket. Armed and lifted like {@link #stockPauses} (a lost batch, a player at the station) and saved with
     * it ({@code FluidPauses}, only while one exists).
     */
    private final Map<String, StockRulePause> fluidPauses = new LinkedHashMap<>();
    /**
     * The production stations of this aisle whose own block is currently showing the safety stop
     * ({@code WarehouseProductionBlock#STOPPED}, M20), by world position. Derived and never saved.
     * <p>
     * It is a <b>set</b> rather than a flag for one reason: a lamp lives in a block state, which survives every save,
     * so a station that leaves this warehouse — broken, turned away from the aisle, or its pattern deleted — would
     * otherwise keep burning for a warehouse that is not watching it any more. The next pass walks what it lit last
     * time and puts out whatever it did not light again, which is the counterpart M15 had to add for the stock
     * keeper's comparator ({@link #clearKeeperRuleState}). It also keeps a warehouse without a pause from resolving a
     * single station.
     */
    private final Set<BlockPos> stoppedStations = new LinkedHashSet<>();
    /**
     * Whether one pass has looked at <b>every</b> production station of this aisle since this controller was loaded, so
     * {@link #stoppedStations} may be trusted to know about every lit lamp (M20 review fix).
     * <p>
     * A lamp lives in a block state and therefore survives every save, while the set above does not: after a load the set
     * is empty and a station's lamp may well be burning. Without this flag the cheap guard of
     * {@link #refreshProductionStops} ("no pause and nothing lit, so nothing to do") would read that empty set as proof
     * and return for ever, leaving a red light nothing can put out — and the same would happen to a station that was
     * unloaded during a pass while the last pause was lifted. One sweep per load costs one block entity lookup per
     * production station, once; afterwards a warehouse that has never lost a batch pays nothing again. A pass that could
     * not reach every station does not set it, so the next one tries again.
     */
    private boolean stopsSwept;
    /** Production orders of this aisle ({@code docs/warehouse-system.md} §3.5, ADR-024). Saved. */
    private final ProductionOrders<ItemKey, RackPosition> productionOrders =
            new ProductionOrders<>(configuredMaxProductionOrders());
    /**
     * Ticks a production station's patterns may go without the fluid of an open order's unfinished tank line before the
     * order is cancelled (issue #70, ADR-093): a player who clears a fluid cell and sets it again sends two packets, and
     * the order must survive the moment between them.
     */
    public static final int PATTERN_FLUID_GRACE_TICKS = 100;
    /**
     * Production stations whose patterns stopped naming the fluid of an open order's unfinished tank line, by the game
     * time that began ({@link #onProductionPatternsEdited}); decided by {@link #settleFluidPatternMarks} once the grace
     * has passed. Only marked stations are looked at, never the world. Not saved: a mark lost to a restart leaves the
     * order to its ordinary timeout.
     */
    private final Map<RackPosition, Long> fluidPatternMarks = new HashMap<>();
    /** The Recipe Selector stations of this aisle (ADR-085): which select, their gate, arm pass and holds. Not saved. */
    private final SelectorStations selectors = new SelectorStations(this, productionOrders);
    /** Job planning and reservations; derived from the crane's job, not saved. */
    private final CraneDispatch dispatch = new CraneDispatch(this);
    /** What the filter cells of this aisle's patterns allow (ADR-082); asked at clicks and passes, never ticked. */
    private final FilterMatchCache filterMatches = new FilterMatchCache();
    /**
     * The Warehouse Optimizer orders of this warehouse (issue #46, ADR-079), by optimizer: the items each asked to move
     * up to a better storage location, its trips left and what it moved. Saved
     * ({@link ControllerPersistence#OPTIMIZER_ORDERS_TAG}) only while there is one.
     */
    private final OptimizerOrders<ItemKey, RackPosition> optimizerOrders = new OptimizerOrders<>();
    /**
     * The cranes of this warehouse and, while it has more than one, the traffic between them (issue #14, ADR-075). The
     * list of cranes and their last known claims are saved ({@link ControllerPersistence#CRANES_TAG}) only while there
     * are several; a warehouse of one crane never runs any of it.
     */
    private final CraneTraffic traffic = new CraneTraffic(this);
    /**
     * The docks of cranes the warehouse has no room for any more but keeps until they are parked on their own docks
     * (issue #14, ADR-075 §2.5). Worked out on every relink, never saved: the first relink after a load finds them
     * again.
     */
    private Set<BlockPos> leavingDocks = Set.of();
    /**
     * Docks the rails reach but the cap left out after the scan: places that stranded members keep, and parked cranes
     * the warehouse has no room for any more. Added to the scan's own refused docks on the controller's goggles.
     */
    private int docksLeftOut;
    /** Whether the docks left out now were already scanned away once ({@link #relinkCranes}). */
    private boolean rescannedForLeftOut;
    /**
     * The whole warehouse — every straight aisle of the connected rail network, with their letters; {@code null}
     * without dock. Saved (ADR-033).
     * <p>
     * A warehouse that never bends is a network of exactly one branch, so this is literally the single aisle every
     * version up to 0.5.0 held: the same rack positions, the same addresses, the same containment. The branches are
     * rediscovered from the rails on every re-link; what is saved is what lets a reload answer before the first scan
     * and what the remap compares a new shape against.
     */
    @Nullable
    private WarehouseLayout layout;
    /** The aisle letters and origin ends pinned to the lines of rails ({@link BranchTable}). Saved with the network. */
    private final BranchTable branchTable = new BranchTable();
    /**
     * The names a player has given this warehouse's aisles (M25, issue #15, ADR-038). Saved in its own top-level tag
     * ({@link ControllerPersistence#NAMES_TAG}).
     * <p>
     * <b>Written on a player's click and never otherwise.</b> There is no tick path, no derivation and no scan: a
     * naming click calls {@link #setAisleName} or {@link #clearAisleName}, which saves and syncs once, and a changed
     * aisle letter carries the name with it ({@link #onAisleLetterChanged}). That is the whole write surface, which is
     * also why a label does not flicker when a chunk unloads or a dock is rebuilt — the names outlive the warehouse
     * they decorate and are lost only with the controller itself.
     */
    private final AisleNames names = new AisleNames();
    /**
     * The aisle letter the value box carried before the change being handled, so {@link #onAisleLetterChanged} can
     * move a name off it <b>whether or not this controller has a warehouse right now</b> (M25 review fix).
     * <p>
     * Not saved, and it does not have to be: the value box's own value is, and this is read back from it in
     * {@link #read}. {@code ScrollValueBehaviour#read} assigns its field directly without the callback, so a load can
     * never be mistaken for a scroll.
     */
    private char carriedAisleLetter = StorageAddress.FIRST_AISLE;
    private ControllerStatus status = ControllerStatus.NO_DOCK;

    // --- server only, not saved ---
    @Nullable
    private BlockPos linkedDock;
    private boolean relinkRequested = true;
    /** A dock stands in front but faces another direction ({@link ControllerStatus#DOCK_MISALIGNED}). */
    private boolean dockMisaligned;
    /**
     * The dock in front is still a crane of another warehouse, out on its rails, and this controller waits until it is
     * parked ({@link ControllerStatus#DOCK_IN_OTHER_WAREHOUSE}, issue #76).
     */
    private boolean dockInOtherWarehouse;
    private long nextRelinkTick;
    private long nextSnapshotTick;
    private long nextProductionTick;
    private long nextStockRuleTick;
    private long nextPortTick;
    private long nextListTick;
    /**
     * The terminals of this warehouse that are working a clipboard order off (M23, issue #19, ADR-036).
     * <p>
     * <b>Nothing of a list order is saved here.</b> The order itself lives in its terminal's own block entity, where
     * the clipboard it belongs to lies in a slot; this set is only the controller's note of <i>which</i> terminals are
     * worth a call, so that a warehouse without a list order costs nothing per tick and one with a list order does not
     * resolve every output station's block entity to find it. It is rebuilt from the world whenever
     * {@link #listTerminalsDirty} says so — on every membership change, which is also what a terminal's chunk load
     * fires ({@link #onMemberChanged}) — and an entry whose terminal is gone, unloaded or finished drops out of it on
     * the next walk. A set that is wrong is therefore self-healing and can lose no order.
     */
    private final Set<BlockPos> listTerminals = new LinkedHashSet<>();
    private boolean listTerminalsDirty = true;
    /**
     * Every keeper of the aisle is re-read on the next tick. Set on load, after a layout change and on every re-link
     * check, so a keeper edited while this controller was unloaded is picked up at the latest one
     * {@code geometryRefreshTicks} later. Single edits do not go through it: they are applied at once
     * ({@link #onStockRulesChanged}).
     */
    private boolean stockRulesRefreshPending = true;
    /**
     * The home points of this warehouse are judged again on the next tick (M21, ADR-034). Set on load, after a layout
     * change, on every re-link check and whenever a home point joins or leaves, so a lamp is never more than one
     * {@code geometryRefreshTicks} behind the truth.
     */
    private boolean homePointsRefreshPending = true;
    /**
     * The rack position of the home point this warehouse's crane really waits at, or empty while the dock is home.
     * Derived from the membership records and never saved: the records are, and the first tick after a load decides it
     * again.
     */
    private Optional<RackPosition> servingHomePoint = Optional.empty();
    /**
     * The live demand ids of this warehouse's fluid outputs and where they stand (issue #77, ADR-094). Not saved: each
     * output registers its saved id when it loads ({@link #setFluidDemand}).
     */
    private final Map<UUID, RackPosition> liveFluidDemands = new HashMap<>();
    /**
     * Why a Fluid Output's fluid cannot be made, by its demand id (issue #84, ADR-098). Derived and unsaved: refreshed by
     * the output's make evaluation, dropped when its demand ends or its id is renewed ({@link #clearFluidDemand}).
     */
    private final Map<UUID, FluidMakeRefusal> fluidMakeRefusals = new HashMap<>();
    /**
     * The demand ids of Fluid Outputs with the make option on that had a pulse since the last tick (issue #84, ADR-098
     * D2): each is evaluated once on the next server tick ({@link #tickFluidOutputPulses}), never inside the neighbour
     * update that carried the pulse. Unsaved: a lost entry is picked up by the next rule pass.
     */
    private final Set<UUID> pulsedFluidDemands = new LinkedHashSet<>();
    /**
     * The demand ids the pulse queue evaluated in this tick (plan P7): the rule pass of the same tick skips them, so an
     * output is evaluated at most once per tick. Cleared at the start of every tick's queue drain; unsaved.
     */
    private final Set<UUID> fluidMakeEvaluatedThisTick = new HashSet<>();
    /** Where the next rule pass over the outputs that make their fluid starts (round robin, D2); unsaved. */
    private int fluidMakeCursor;
    /** Planner runs of the Fluid Output make evaluation since this controller was loaded; for GameTests. */
    private int fluidMakePlans;
    /**
     * Whether {@link #liveFluidDemands} is still to be rebuilt from the loaded fluid output members (issue #77): an
     * output that loaded before this controller could not register itself. Done once on the first tick after a load.
     */
    private boolean fluidDemandsRebuildPending = true;
    /** GameTests only: fluid outputs treated as unloaded ({@link #setFluidOutputUnloadedForTest}). Always empty in play. */
    private final Set<RackPosition> fluidOutputsUnloadedForTest = new HashSet<>();
    /**
     * The <b>world positions</b> of the home points this controller last wrote a lamp to, so it can switch them off
     * again — including the ones whose aisle a player has just broken away.
     * <p>
     * World positions on purpose, not rack positions: a label means a block only through the layout it belongs to, and
     * the moment that aisle is gone the label names nothing, which is exactly how a stock keeper's lamp was left
     * burning for ever (M21 review). A block position never stops meaning the block it meant.
     */
    private final Set<BlockPos> writtenHomePoints = new HashSet<>();
    /**
     * A restore is waiting to be finished on the first tick that knows the game time: restored orders have no deadline
     * yet, and a saved production plan has not been checked yet ({@code ProductionOrders#validatePlans}).
     */
    private boolean productionRestorePending;
    /** Rate limit for the "could not read storage location" line: a second, different inventory stays reportable. */
    private final LogThrottle snapshotFailures = new LogThrottle();
    /**
     * Result items credited to production orders through the <b>arrival</b> channel since the last observation of the
     * stock level, by item ({@link #onResultStored}, M15 part 2).
     * <p>
     * The same items are in the stock index too, so the level-based channel has to leave them out or an order would be
     * credited twice for one physical batch ({@link ProductionOrders#observeResult(Object, long, long, long, long)}).
     * Derived, cleared by every observation pass and never saved: it only ever holds one tick's worth of arrivals.
     */
    private final Map<ItemKey, Long> storedCredits = new HashMap<>();

    // --- goggles ---
    private ControllerGoggleSummary summary = ControllerGoggleSummary.NONE;
    private final SyncThrottle summarySync = new SyncThrottle(GoggleObservers.SUMMARY_SYNC_MIN_INTERVAL_TICKS);
    /**
     * What the aisle's stock rules are doing, for the controller's goggle lines (M15, issue #3): how many rules govern
     * an item, how many of them call for it and how many of them stop it from being stored.
     * <p>
     * Derived and <b>not</b> saved, refreshed by the rule tick ({@link #tickStockKeepers}) rather than while a summary
     * is built: a goggle summary is rebuilt on every observation, and reading three counters per rule per tick for as
     * long as a player looks at the block is work nobody asked for. Enforcement never reads these numbers.
     */
    private int governingRules;
    private int rulesBelowMinimum;
    private int rulesAtMaximum;
    /**
     * The aisle's rules with their status and levels, computed at most once per tick ({@link #stockRuleEvaluations()}).
     * Display state for the lamps, the comparators, both goggle surfaces and an open keeper screen; never read by
     * anything that moves an item.
     */
    private List<StockRuleEvaluation<ItemKey>> ruleEvaluations = List.of();
    private long ruleEvaluationTick = Long.MIN_VALUE;
    /** The rule set {@link #ruleEvaluations} was computed from, compared by identity so an edit invalidates it. */
    @Nullable
    private StockRules<ItemKey> ruleEvaluationOf;
    /**
     * What automatic restocking last decided about each item, by item (M15 part 2, issue #3) — the overlay every
     * surface reads on top of the three numbers ({@link RestockOutcome#refine}).
     * <p>
     * Derived and <b>not</b> saved: it is recomputed by the restock pass every {@code stockRuleIntervalTicks}, and an
     * outcome that is out of date for one second says nothing a player acts on. Only outcomes that really say
     * something are kept, so a warehouse whose rules are all satisfied holds an empty map and refines nothing. The
     * map instance is replaced only when the outcomes really changed, which is what {@link #ruleEvaluations} compares
     * against.
     */
    private Map<ItemKey, RestockOutcome> restockOutcomes = Map.of();
    /**
     * The ingredient a waiting rule needs a player to supply, by item (M15 part 2, issue #3): the other half of
     * {@code RestockDecision}, kept because it is the one thing a player can act on and the planner is the only place
     * that knows it ({@link RestockOutcome#WAITING_FOR_INGREDIENTS}).
     * <p>
     * Derived and not saved, like {@link #restockOutcomes}, and only filled for the rules that really wait — which is
     * why it is a second map rather than a field on every outcome.
     */
    private Map<ItemKey, ItemKey> restockMissing = Map.of();
    /** The outcomes {@link #ruleEvaluations} was computed with, by identity (see {@link #restockOutcomes}). */
    private Map<ItemKey, RestockOutcome> ruleEvaluationRestock = Map.of();
    /**
     * What automatic restocking last decided about each <b>fluid</b> row, by fluid (issue #83, ADR-097): the sibling of
     * {@link #restockOutcomes} for the keeper's FLUID rows, kept apart so an item row and a fluid row on the same filled
     * container never share an outcome. Derived, not saved, and replaced (never mutated) when it changes.
     */
    private Map<FluidKey, RestockOutcome> fluidRestockOutcomes = Map.of();
    /** Plans made by FLUID keeper rows since load; GameTests only (issue #83), never saved. */
    private int restockFluidPlans;
    /** What a waiting fluid row needs a player to supply, by fluid, as its filled bucket or an item (issue #83). */
    private Map<FluidKey, ItemKey> fluidRestockMissing = Map.of();
    /**
     * The aisle's item rules with the restock overlay, before the fluid and package rows are merged in: what the restock
     * pass reads, where a fluid or package row is an empty placeholder that governs nothing (issue #83, B1). Computed in
     * the same cache entry as {@link #ruleEvaluations}.
     */
    private List<StockRuleEvaluation<ItemKey>> itemRuleEvaluations = List.of();
    /** The aisle's fluid rules judged in millibuckets, in fluid-rule order; same cache entry. */
    private List<StockRuleEvaluation<FluidKey>> fluidRuleEvaluations = List.of();
    /** The fluid outcomes {@link #ruleEvaluations} was computed with, by identity. */
    private Map<FluidKey, RestockOutcome> ruleEvaluationFluidRestock = Map.of();

    // --- chunk loading (M19, issue #10, ADR-031); server only, and only the give-up bound is saved ------------------
    /**
     * Re-decide the chunk hold on the next tick. Set from every place that changes what the aisle has to do (a job, a
     * request, an order, a collecting port), from every place that changes the aisle itself, and from {@link #onLoad()}.
     * <p>
     * <b>Flag and defer</b> is the whole point ({@code AisleChunkTickets}): taking a ticket loads a chunk synchronously,
     * which loads block entities, which would take tickets — re-entrantly, and from inside
     * {@code Level#tickBlockEntities}' fresh-block-entity pass in the case of {@code onLoad()}. Only {@link #tick()} ever
     * calls into NeoForge.
     */
    private boolean chunkKeepDirty = true;
    /**
     * Game tick at which the hold must be re-decided without any event ({@link ChunkKeepDecision#NO_RECHECK} while
     * nothing is pending): the linger and the give-up deadline, and while holding a bounded safety re-check. An aisle that
     * holds nothing schedules nothing at all, so a server with the feature off pays one boolean and one long compare per
     * controller tick. A <b>refused</b> aisle therefore waits for an event too, and is woken by
     * {@code AisleChunkTickets#wakeRefused} when a slot of its dimension frees up.
     */
    private long chunkKeepRecheckTick = ChunkKeepDecision.NO_RECHECK;
    /** When the last work disappeared, for the release linger; {@link ChunkKeepDecision#NOT_SET} while there is work. */
    private long chunkKeepIdleSince = ChunkKeepDecision.NOT_SET;
    /** What the goggles say about the hold. Derived, synced inside {@link ControllerGoggleSummary}. */
    private ChunkKeepReason chunkKeepReason = ChunkKeepReason.NONE;
    /** Chunks held right now, or (while refused) how many the footprint would need. */
    private int chunkKeepChunks;
    /**
     * The hold gave up on this work and must not be taken again until the work really changed — or disappeared, which is
     * the escape hatch. <b>Saved</b> together with {@link #chunkKeepFingerprint} ({@code ControllerPersistence}): the work
     * it refuses is saved, so a flag that lived only as long as this instance would let every reload and every restart
     * take the whole footprint again for work that had already proved unservable (M19 review).
     */
    private boolean chunkKeepGaveUp;
    /** Which work {@link #chunkKeepGaveUp} was decided on: the job, request and order ids ({@link #chunkWorkFingerprint}). */
    private long chunkKeepFingerprint;
    /** The config generation this controller last decided with, so a config reload takes effect within one tick. */
    private int chunkKeepConfigGeneration = Integer.MIN_VALUE;
    /** The aisle's chunk footprint, cached per layout instance ({@link AisleChunkSpan}); recomputed nowhere else. */
    private int[] chunkFootprintCache = EMPTY_FOOTPRINT;
    @Nullable
    private WarehouseLayout chunkFootprintOf;
    /** Rate limit for the "cannot hold chunks" line, so a permanently capped aisle does not fill the log. */
    private final LogThrottle chunkKeepRefusals = new LogThrottle();

    public WarehouseControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        // A Recipe Selector order is "in the line" by its station's selection, which the order book cannot see (#74).
        productionOrders.useInLineRule(selectors::inLine);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        // Every face except the one touching the dock and the bottom shows the value box.
        aisleLetter = new AisleLetterBehaviour(WareworksLang.translateDirect(WareworksLang.CONTROLLER_AISLE_LETTER), this,
                new CenteredSideValueBoxTransform((state, side) -> side != Direction.DOWN
                        && side != state.getOptionalValue(WarehouseControllerBlock.FACING).orElse(null)));
        // Default by direct field write: setValue would run the callback while level == null.
        aisleLetter.value = AisleLetterBehaviour.FIRST_INDEX;
        aisleLetter.withCallback(this::onAisleLetterChanged);
        behaviours.add(aisleLetter);
    }

    // --- API -----------------------------------------------------------------------------------------------------

    /** Direction from the controller to its dock. */
    public Direction facing() {
        return getBlockState().getOptionalValue(WarehouseControllerBlock.FACING).orElse(Direction.NORTH);
    }

    /** Where the dock of this controller must stand. */
    public BlockPos dockPos() {
        return worldPosition.relative(facing());
    }

    /** The aisle letter of the value box. */
    public char aisleLetter() {
        return aisleLetter == null ? StorageAddress.FIRST_AISLE : aisleLetter.letter();
    }

    /** The name a player gave the aisle with this letter (M25, issue #15); empty when it has none. Server. */
    public Optional<String> aisleName(char aisle) {
        return names.nameOf(aisle);
    }

    /** Every named aisle of this warehouse, in letter order; an unmodifiable snapshot. Server. */
    public SortedMap<Character, String> aisleNames() {
        return names.entries();
    }

    /** Whether no aisle of this warehouse has a name — the case every surface has to cost nothing for. Server. */
    public boolean hasNoAisleNames() {
        return names.isEmpty();
    }

    /**
     * The names of the aisles this warehouse <b>really has</b>, in letter order; what the display board shows
     * (M25, issue #15, ADR-038). Empty without a warehouse. Server.
     * <p>
     * Filtered by the warehouse's own letters, unlike {@link #aisleNames()}, which is the whole saved table. A name
     * can outlive the aisle it was given to — an aisle torn down leaves its label behind on purpose, so that rebuilding
     * it brings the label back — and a board is a surface that names rows of <i>this</i> warehouse, so a label with no
     * aisle behind it must not stand on one. The controller's goggles filter it the same way for free, because they
     * list the aisles themselves and read the name per aisle.
     */
    public SortedMap<Character, String> namedAisles() {
        if (names.isEmpty())
            return Collections.emptySortedMap();
        WarehouseLayout shown = layout;
        if (shown == null)
            return Collections.emptySortedMap();
        SortedMap<Character, String> named = new TreeMap<>();
        String letters = shown.branchLetters();
        for (int aisle = 0; aisle < letters.length(); aisle++) {
            char letter = letters.charAt(aisle);
            names.nameOf(letter).ifPresent(name -> named.put(letter, name));
        }
        return Collections.unmodifiableSortedMap(named);
    }

    /**
     * Names the aisle with this letter, as a player's click does ({@link AisleNaming}): {@code raw} goes through
     * {@link AisleName#sanitize}, and a text that sanitises to blank clears the name rather than storing an invisible
     * one. Saves and syncs once, and only when something really changed.
     *
     * @return the name as it is now stored, or {@link AisleName#NONE} when the aisle ends up unnamed
     */
    public String setAisleName(char aisle, @Nullable String raw) {
        String name = AisleName.sanitize(raw);
        if (names.nameOf(aisle).orElse(AisleName.NONE).equals(name))
            return name;
        if (!names.set(aisle, name))
            return AisleName.NONE; // not an aisle letter: nothing to name
        nameChanged();
        return name;
    }

    /**
     * Takes the name off the aisle with this letter.
     *
     * @return whether there was a name to take off, so a caller can leave an already-unnamed aisle unmentioned
     */
    public boolean clearAisleName(char aisle) {
        if (!names.clear(aisle))
            return false;
        nameChanged();
        return true;
    }

    /**
     * The one write path of the name table: save it and let the clients that draw it know.
     * <p>
     * The goggle summary is <b>rebuilt here</b>, not only in {@link #onGoggleObserved()}. That method is the only
     * other place that calls {@link #createSummary()}, so without this the packet a naming click sends would carry
     * the summary from the last time somebody looked at the block — and the new line would wait for the next look
     * instead of appearing on the click that caused it. It costs a handful of field reads, once per player click
     * (ADR-026), and it is what makes a name visible at the moment a player gives it, including on a controller a
     * player is looking at while naming an aisle through one of its interfaces.
     */
    private void nameChanged() {
        setChanged();
        if (level != null && !level.isClientSide && !isVirtual() && !isRemoved())
            summary = createSummary();
        sendData();
    }

    public ControllerStatus status() {
        return status;
    }

    /**
     * The aisle at the dock with its letter; empty without dock (and on clients, which receive only the goggle
     * summary). This is the whole warehouse of every build that never bends; {@link #warehouse()} answers for all of
     * its aisles.
     */
    public Optional<BranchLayout> layout() {
        return layout == null ? Optional.empty() : Optional.of(layout.firstBranch());
    }

    /** The whole warehouse — every aisle of the rail network; empty without dock and on clients. */
    public Optional<WarehouseLayout> warehouse() {
        return Optional.ofNullable(layout);
    }

    /**
     * Server: whether this controller has an aisle and is linked to the dock at {@code dock} — its own, or the dock of
     * another crane of its warehouse (issue #14).
     */
    public boolean isLinkedTo(BlockPos dock) {
        return layout != null && (dock.equals(linkedDock) || isMemberDock(dock));
    }

    /**
     * Server: whether this controller lists the dock at {@code dock} as one of its cranes — also before its first
     * relink after a load, when the list comes from the save and {@link #isLinkedTo} does not know its own dock yet.
     */
    public boolean listsCrane(BlockPos dock) {
        for (CraneMember member : traffic.members()) {
            if (member.dock().equals(dock))
                return true;
        }
        return false;
    }

    /**
     * Whether the crane at {@code dock} is kept only until it is parked on its own dock: the warehouse has no room for
     * it any more (issue #14, ADR-075 §2.5). It takes no new job.
     */
    public boolean isLeaving(BlockPos dock) {
        return leavingDocks.contains(dock);
    }

    /** Whether the dock at {@code dock} is crane 2 or later of this warehouse. */
    private boolean isMemberDock(BlockPos dock) {
        for (CraneMember member : traffic.members()) {
            if (member.number() > 1 && member.dock().equals(dock))
                return true;
        }
        return false;
    }

    /**
     * The traffic between this warehouse's cranes while it has more than one (issue #14, ADR-075); empty for a
     * warehouse of one crane, which never runs any of it.
     */
    public Optional<CraneTraffic> traffic() {
        return traffic.active() ? Optional.of(traffic) : Optional.empty();
    }

    /** The cranes of this warehouse in crane order, crane 1 at its own dock first; empty without a warehouse. */
    public List<CraneMember> craneMembers() {
        return traffic.members();
    }

    /** How many cranes this warehouse has: 1 for every warehouse with one dock, 0 without a warehouse. */
    public int craneCount() {
        return layout == null ? 0 : Math.max(1, traffic.members().size());
    }

    /**
     * Server: every loaded crane of this warehouse, crane 1 first — the one at its own dock
     * ({@link #linkedDockEntity()}) and every member whose chunk is loaded. For a warehouse of one crane this is
     * exactly the linked dock.
     */
    public List<StackerCraneBlockEntity> cranes() {
        if (!traffic.active())
            return linkedDockEntity().map(List::of).orElse(List.of());
        List<StackerCraneBlockEntity> cranes = new ArrayList<>(traffic.members().size());
        for (CraneMember member : traffic.members())
            craneOf(member).ifPresent(cranes::add);
        return cranes;
    }

    /** Server: the loaded crane of {@code member}, if its dock still is that crane of this warehouse. */
    public Optional<StackerCraneBlockEntity> craneOf(CraneMember member) {
        if (member.number() == 1)
            return linkedDockEntity();
        if (level == null || level.isClientSide || layout == null || !level.isLoaded(member.dock()))
            return Optional.empty();
        if (!(level.getBlockEntity(member.dock()) instanceof StackerCraneBlockEntity crane) || crane.isRemoved())
            return Optional.empty();
        return crane.membership().filter(frame -> frame.number() == member.number()
                && frame.controller().equals(worldPosition)).map(frame -> crane);
    }

    /** Server: the linked dock, if its chunk is loaded and it still stands there with the controller's facing. */
    public Optional<StackerCraneBlockEntity> linkedDockEntity() {
        BlockPos pos = linkedDock;
        if (pos == null || layout == null || level == null || level.isClientSide || !level.isLoaded(pos))
            return Optional.empty();
        return level.getBlockEntity(pos) instanceof StackerCraneBlockEntity dock && !dock.isRemoved()
                && dock.facing() == facing() ? Optional.of(dock) : Optional.empty();
    }

    /** All members (storage locations and stations) in {@link RackPosition#ORDER}. */
    public List<LocationRecord> locations() {
        return membership.records();
    }

    public List<LocationRecord> storageLocations() {
        return membership.records(LocationKind.STORAGE);
    }

    /** How many storage locations this aisle has, without building the record list ({@link #storageLocations()}). */
    public int storageLocationCount() {
        return membership.storageCount();
    }

    /**
     * How many storage locations of this aisle count an inventory of their own: {@link #storageLocationCount()} minus
     * the shared-inventory aliases ({@code docs/warehouse-system.md} §3.1.1).
     * <p>
     * This is the number to put opposite {@link #occupiedStorageLocationCount()}, which can never count an alias: an
     * alias is indexed with empty counts on purpose, so a ratio against {@link #storageLocationCount()} could never
     * reach full on an aisle with a double chest or an item vault behind several interfaces (M14 review fix). Fluid
     * bays are in this total, which is why the used count opposite it is not the item index's alone. Two field reads,
     * like the plain count.
     */
    public int countedStorageLocationCount() {
        return membership.storageCount() - sharedInventories.aliasCount();
    }

    /**
     * How many of the {@link #countedStorageLocationCount() counted} storage locations hold something: an inventory
     * holding at least one item, or a fluid bay holding fluid. The number to put opposite that total, which the
     * Warehouse Summary's "Locations" line and the "Warehouse Number" display source do (issue #32).
     * <p>
     * The item index alone is not enough: a fluid bay is a storage location and therefore in the total, but its item
     * snapshot has zero slots, so the item index never counts it occupied however full it is, and a warehouse with a
     * single fluid bay could never read full. Nothing is counted twice: the fluid index holds exactly the bays that
     * hold fluid (an emptied bay is removed from it), and none of those is ever occupied in the item index. A bay reads
     * no item inventory, so its identity is its own position and it is never an alias, which keeps it in the total.
     * <p>
     * The fluid index is not saved, so in the first ticks after a load the bays fill back in over one snapshot cycle,
     * exactly like the fluid lines themselves. Two field reads.
     */
    public int occupiedStorageLocationCount() {
        return stock.occupiedLocations() + fluidStock.occupiedLocations();
    }

    public List<LocationRecord> inputStations() {
        return membership.records(LocationKind.INPUT);
    }

    public List<LocationRecord> outputStations() {
        return membership.records(LocationKind.OUTPUT);
    }

    /** The fluid intake records of this aisle (issue #77, ADR-094). */
    public List<LocationRecord> fluidInputStations() {
        return membership.records(LocationKind.FLUID_INPUT);
    }

    /** The fluid output records of this aisle (issue #77, ADR-094). */
    public List<LocationRecord> fluidOutputStations() {
        return membership.records(LocationKind.FLUID_OUTPUT);
    }

    /** The kind of the member recorded at {@code rack}. */
    Optional<LocationKind> kindAt(RackPosition rack) {
        return membership.kindAt(rack);
    }

    /** Whether {@code rack} reads an inventory another storage location counts (planning skips it). */
    boolean isStorageAlias(RackPosition rack) {
        return sharedInventories.isAlias(rack);
    }

    /**
     * What the store filter of the storage location at {@code rack} says about {@code key}
     * ({@code docs/warehouse-system.md} §3.1, ADR-021): the planner's {@code storeFilter}. One map lookup, plus the
     * filter's own test for a filtered location.
     * <p>
     * A location whose filter this controller has not read yet (restored from a save, or freshly joined and still
     * queued for its snapshot) is resolved once through {@link #readStoreSettingsAt} instead of being treated as
     * unfiltered — see {@link AisleFilters} for why that matters after every world load.
     * <p>
     * <b>One function for storage locations and accepting warehouse ports alike</b> (M17, issue #12): the planner asks
     * the same {@code storeFilter} about both, and the cache that knows the answer is asked. A port's filter is one
     * concrete item, so {@link AislePorts#filterMatch} is an equality test and answers {@code null} for everything that is
     * no cached port — one lookup in a map that is empty for a warehouse without them.
     * <p>
     * <b>It is also the only gate for the two store rules a location reports itself</b> (M28): a location that accepts
     * no storing, and a location that holds one item type only and is not committed to this one, answer
     * {@link FilterMatch#REJECTED} here. That puts them exactly where a store filter already decides — before the
     * capacity estimate, before any live simulation and before a refusal could be remembered — so the planner needs no
     * change and a {@code RETRIEVE} reroute still ranks such a location last instead of dropping it (§8).
     */
    FilterMatch storeFilterMatch(RackPosition rack, ItemKey key) {
        if (level == null)
            return FilterMatch.UNFILTERED;
        FilterMatch port = ports.filterMatch(rack, key);
        return port != null ? port : filters.match(level, rack, key, storeSettingsResolver, storeCommitment);
    }

    /**
     * Whether the storage location at {@code rack} holds, and awaits, nothing but {@code key} — the test behind
     * {@link StorageMember#holdsOneTypeOnly()}, asked by {@link AisleFilters#match} for such a location only.
     * <p>
     * <b>The reservations are half of the answer, and the half that is easy to forget.</b> The stock index alone says
     * what is <i>inside</i> the location; it says nothing about the items a crane is already carrying towards it. An
     * empty one-type location with a cobblestone job in flight would otherwise accept a dirt job planned in the same
     * window, and two item types would be on their way into a location whose whole premise is one. Nothing is lost when
     * that happens — the second delivery is rerouted (§8) — but it is a wasted trip and an inexplicable one, so the
     * ledger is consulted beside the index: the location may reserve capacity for {@code key} and for nothing else.
     * <p>
     * Both reads are the ones the planner already does per candidate ({@code ReservationView#reservedCapacity}), and a
     * one-type location holds at most one item type by construction, so this is O(1) for the only locations that ask it.
     */
    private boolean committedTo(RackPosition rack, ItemKey key) {
        for (ItemKey stored : stock.countsAt(rack).keySet()) {
            if (!stored.equals(key))
                return false;
        }
        ReservationView<ItemKey, RackPosition> reserved = dispatch.reservations();
        return reserved.reservedCapacity(rack) == reserved.reservedCapacity(rack, key);
    }

    /**
     * The storage priority of the storage location at {@code rack} ({@code docs/warehouse-system.md} §3.1, ADR-028,
     * M16): the planner's {@code storePriority}, higher fills first and empties last (issue #47, ADR-078). One map
     * lookup.
     * <p>
     * Like {@link #storeFilterMatch} it resolves a location this controller has not read yet through
     * {@link #readStoreSettingsAt} — the <b>same</b> one-shot resolve, down to the same {@link #storeSettingsResolver}
     * instance, which reads filter and priority together, so the first plan after a world load already stores into the
     * preferred rack instead of the nearest one.
     */
    int storePriorityAt(RackPosition rack) {
        return level == null ? AisleFilters.NO_PRIORITY : filters.priorityOf(rack, storeSettingsResolver);
    }

    /**
     * Whether the storage location at {@code rack} takes <b>filled containers</b> rather than items — a fluid bay
     * (M30 step 9, issue #21, D6). From the same cache and the same one-shot resolve as the store filter and the
     * priority, so it is one hash map read per candidate ({@link AisleFilters#takesFluidContainers}).
     * <p>
     * It is read by {@code CraneDispatch} twice and nowhere else. Once as the <b>insert estimate</b>: a fluid bay's
     * snapshot has zero slots, so the snapshot estimate answers 0 and the planner's capacity gate would drop the bay
     * before any live call. That gate must keep dropping a warehouse interface whose chest was taken away, which
     * reports the <i>same</i> empty snapshot for the opposite reason, so the estimate asks this positive question
     * instead of reading anything into an empty snapshot. And once as {@code PlannerInput#allOrNothing}, the rule that
     * keeps a <b>reroute</b> from offering a bay part of a carry it would refuse whole (M30 review fix).
     */
    boolean takesFluidContainers(RackPosition rack) {
        return level != null && filters.takesFluidContainers(rack, storeSettingsResolver);
    }

    /**
     * Package mode's empty-bay rule (issue #40, owner decision E3): whether the crane must not put {@code key} into the
     * storage location at {@code rack}. True only with package mode on, for a <b>package</b>, at an item rack bay that
     * is <b>empty</b> (per index) and carries no Create Package Filter in its filter slot: a bay holds one item key and
     * every box is its own key, so it would hold one box. A bay already holding that very box key, a bay with a Package
     * Filter, a chest behind an interface and every loose key are untouched.
     * <p>
     * The planner's {@code storeExcluded}, so it applies to every path that stores into a location: the store plan,
     * every reroute into storage and the optimizer's relocations. With package mode off it answers false after one
     * config read, and nothing else is asked.
     */
    public boolean packageModeExcludes(RackPosition rack, ItemKey key) {
        if (!PackageModeGate.enabled() || level == null || !PackageModeGate.isPackage(key))
            return false;
        return stock.countsAt(rack).isEmpty() && filters.isBayWithoutPackageFilter(rack, storeSettingsResolver);
    }

    /**
     * Reads the store settings of {@code rack} straight from its member — filter, priority, the two store rules of M28
     * and the fluid dedication of M30 ({@link AisleFilters#read}) — for the one lookup {@link AisleFilters} does per
     * location that was never read into the cache. All of them in one lookup on purpose: the planner may ask for any of
     * them first, and a setting the controller has not read must never be guessed. Empty while the position is not
     * loaded or holds no storage member.
     */
    private Optional<AisleFilters.StoreSettings> readStoreSettingsAt(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return Optional.empty();
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return Optional.empty();
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof StorageMember member) || blockEntity.isRemoved())
            return Optional.empty();
        return Optional.of(AisleFilters.read(member));
    }

    /**
     * Storage locations of this aisle that carry a store filter <b>that applies</b> (goggle summary).
     * <p>
     * Shared-inventory aliases are excluded (M8 review fix): the planner is only ever given the location that counts an
     * inventory ({@link #sharedInventoryOf}), so a filter on the other half of a double chest can do nothing and must
     * not be reported as an active partition.
     */
    public int filteredLocationCount() {
        return filters.filteredCount(rack -> !sharedInventories.isAlias(rack));
    }

    /**
     * Storage locations of this aisle that carry a storage <b>priority</b> that applies (goggle summary, M16, ADR-028).
     * Shared-inventory aliases are excluded for the same reason as for the filters: a priority on the other half of a
     * double chest can do nothing.
     */
    public int prioritisedLocationCount() {
        return filters.prioritisedCount(rack -> !sharedInventories.isAlias(rack));
    }

    /** Whether the storage location at {@code rack} carries a store filter the planner actually consults. */
    public boolean isStorageFiltered(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return !sharedInventories.isAlias(rack) && filters.isFiltered(rack);
    }

    /** Whether the storage location at {@code rack} carries a storage priority the planner actually consults (M16). */
    public boolean isStoragePrioritised(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return !sharedInventories.isAlias(rack) && filters.isPrioritised(rack);
    }

    /**
     * Whether the storage location at {@code rack} carries a store filter or a storage priority that has <b>no
     * effect</b>, because another location counts the inventory it reads (double chest, item vault) and the planner only
     * asks that one ({@code docs/warehouse-system.md} §3.1.1). Its interface shows this as a goggle hint, so a player can
     * see which of two interfaces on one inventory is the effective one.
     * <p>
     * A <b>priority</b> on an alias is included (M16): it is as dead as a filter there, and which of two interfaces on
     * one inventory is canonical depends on the order {@code SharedInventories.assign} saw them, so the hint is the only
     * way to tell.
     */
    public boolean isStorageFilterShadowed(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return sharedInventories.isAlias(rack) && (filters.isFiltered(rack) || filters.isPrioritised(rack));
    }

    /** Members at rack positions with the wrong facing. */
    public int misalignedCount() {
        return membership.misalignedCount();
    }

    /** Whether member changes wait for the next tick. */
    public boolean isMembershipDirty() {
        return membership.isDirty();
    }

    /**
     * Read-only view of the stock index (item key → storage location → count). A location that reads the same inventory
     * as another one has no counts of its own; see {@link #sharedInventoryOf}.
     */
    public StockView<ItemKey, RackPosition> stockIndex() {
        return stock.readOnlyView();
    }

    /** Total stored amount of {@code key} over all storage locations. */
    public long countOf(ItemKey key) {
        return stock.count(key);
    }

    /**
     * Read-only view of the <b>fluid</b> stock index (fluid key → fluid bay → millibuckets, M30, issue #21, D10):
     * what the controller's goggles, the "Fluid Stock" display source and the warehouse summary's fluid line read.
     * <p>
     * Counted in millibuckets and shown in <b>buckets</b> (D9): a bottle is 250 mB, which buckets cannot express,
     * and a brass bay holds 256 000 mB, which nobody reads. Every surface converts at the edge, with Create's own
     * unit keys, so no reader of this view has to know which way round it is.
     * <p>
     * Empty for every warehouse without a fluid bay, which is every warehouse built before M30 — and that is what
     * keeps an item-only warehouse's readouts byte-identical to what they were.
     */
    public StockView<FluidKey, RackPosition> fluidStockIndex() {
        return fluidStock.readOnlyView();
    }

    /** Read-only view of the reservations of the crane's job (derived from the job, not saved). */
    public ReservationView<ItemKey, RackPosition> reservations() {
        return dispatch.reservations();
    }

    /** Why the last planning run created no job; empty after a planned job or before the first run. */
    public Optional<NoJobReason> lastPlanReason() {
        return dispatch.lastReason();
    }

    /**
     * Every reason of the last planning run that found nothing ({@link #lastPlanReason()} is the first of them): a tank
     * line's wait (issue #70) shows here beside the {@code NOT_IN_STOCK} of the request waiting for the product.
     */
    public Set<NoJobReason> lastPlanReasons() {
        return dispatch.lastReasons();
    }

    /**
     * Why the items waiting at the Warehouse Input at {@code inputPos} were not stored in the last planning run that
     * surveyed that input (issue #53): one of the store answers ({@link NoJobReason#refusesStoring()}), the line its own
     * goggles show while it holds items. Empty when that run stored from it, never reached it, or this position is no
     * station of the aisle. One map lookup, no inventory read.
     */
    public Optional<NoJobReason> storeRefusalAt(BlockPos inputPos) {
        Objects.requireNonNull(inputPos, "inputPos");
        if (layout == null)
            return Optional.empty();
        return rackAt(inputPos).flatMap(dispatch::storeReasonAt).filter(NoJobReason::refusesStoring);
    }

    /** Whether the controller backs off planning after "warehouse full" at game time {@code now}. */
    public boolean isBackingOff(long now) {
        return dispatch.isBackingOff(now);
    }

    /**
     * Rebuilds the reservations from a crane job, as the controller does every dispatch interval with the linked crane's
     * job (adoption after load or when placed behind a busy crane). Public for tests of detached copies.
     */
    public void adoptCraneJob(Optional<TransportJob<ItemKey, RackPosition>> craneJob) {
        dispatch.adopt(Objects.requireNonNull(craneJob, "craneJob"));
        markChunkKeepDirty(); // M19: the job this controller knows about changed
    }

    /** Whether the storage location at {@code rack} waits for a snapshot (content hint, joined, load verification). */
    public boolean isSnapshotPending(RackPosition rack) {
        return pendingSnapshots.contains(Objects.requireNonNull(rack, "rack"));
    }

    /** Number of storage locations waiting for a snapshot. */
    public int pendingSnapshotCount() {
        return pendingSnapshots.size();
    }

    /**
     * The storage location whose stock index entry counts the inventory of {@code rack}: {@code rack} itself, or the one
     * location that counts an inventory several locations read (double chest, vault). Empty until {@code rack} was read.
     */
    public Optional<RackPosition> sharedInventoryOf(RackPosition rack) {
        return sharedInventories.canonicalOf(Objects.requireNonNull(rack, "rack"));
    }

    /**
     * The reservations at the storage location {@code rack} by item type, for the goggles of its interface
     * ({@code docs/warehouse-system.md} §3.1.1): what a crane job brings and what it will take out. A location that reads
     * the same inventory as another one shows the reservations of the location that counts it ({@link #sharedInventoryOf}),
     * where the planner reserves. O(number of reservations).
     */
    public LocationReservationSummary reservationSummaryAt(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return LocationReservationSummary.of(reservations().reservationsAt(sharedInventoryOf(rack).orElse(rack)));
    }

    /** The storage locations reading the same inventory as {@code rack}, the counting one first. */
    public List<RackPosition> locationsSharingInventory(RackPosition rack) {
        return sharedInventories.sharing(Objects.requireNonNull(rack, "rack"));
    }

    /** The address of a rack position of this aisle, whatever stands there; empty outside the aisle or without dock. */
    public Optional<StorageAddress> addressOf(BlockPos pos) {
        return layout == null ? Optional.empty() : layout.addressOf(pos);
    }

    /** The member record at a world position. */
    public Optional<LocationRecord> locationAt(BlockPos pos) {
        if (layout == null)
            return Optional.empty();
        return rackAt(pos).flatMap(rack -> membership.kindAt(rack).map(kind -> new LocationRecord(rack, kind)));
    }

    /**
     * The rack position a world block holds in this warehouse, decided by the member standing there where a corner
     * leaves a choice ({@link #resolveRack}); empty if the block is no rack position at all.
     */
    Optional<RackPosition> rackOf(BlockPos pos) {
        return rackAt(pos);
    }

    /** The world position of a rack position of this warehouse; empty without a warehouse or without that aisle. */
    public Optional<BlockPos> worldPosOf(RackPosition rack) {
        return layout == null ? Optional.empty() : layout.worldPosOf(rack);
    }

    /** The goggle summary as of the last observation (server) or sync (client). */
    public ControllerGoggleSummary summary() {
        return summary;
    }

    /** Server: re-link to the dock on the next tick. */
    public void requestRelink() {
        relinkRequested = true;
    }

    /**
     * Server: re-links to the dock now instead of on the next tick. Called by a dock whose crane has a job but no linked
     * controller (it ticked first after loading, or this controller's chunk does not tick), so the crane's reports reach
     * this controller. One block entity lookup; see {@link #requestRelink} for the regular path.
     */
    public void relinkNow() {
        if (level == null || level.isClientSide || isRemoved() || isVirtual())
            return;
        relink(level.getGameTime());
    }

    /** From the registry: a member at {@code rack} changed. */
    void onMemberChanged(RackPosition rack) {
        membership.markDirty(rack);
        // A terminal that was placed, broken, turned or whose chunk has just come back may hold a clipboard order the
        // warehouse does not know about yet; one boolean is the whole cost of never missing one (M23, issue #19).
        listTerminalsDirty = true;
        // And a port that came or went may be a package door: the next screen push lists it (M27, ADR-065 D9).
        doors.markDirty();
    }

    /**
     * From the registry: the inventory a member at {@code rack} reads changed; read it again soon.
     * <p>
     * A storage location joins the stock-index queue, a <b>collecting</b> warehouse port the collect queue (M18, issue
     * #13) — the same hint channel, the same throttle, the same per-tick budget. A port that does not collect drops the
     * hint here rather than at the block, because a neighbour update need not find the port's settings in step.
     */
    void onContentChanged(RackPosition rack) {
        LocationKind kind = membership.kindAt(rack).orElse(null);
        if (kind == LocationKind.STORAGE)
            pendingSnapshots.addUrgent(rack);
        else if (kind == LocationKind.OUTPUT && ports.at(rack).isCollecting())
            pendingCollections.addUrgent(rack);
        else if (kind == LocationKind.FLUID_INPUT || kind == LocationKind.FLUID_OUTPUT)
            dispatch.onFluidStationChanged(rack); // asked again at the next dispatch (issue #77)
    }

    /**
     * Why the fluid in the fluid intake at {@code rack} waits for a crane (issue #77, ADR-094), as the last dispatch saw
     * it: {@code WAREHOUSE_FULL} (no fluid bay takes it), {@code AT_MAXIMUM} (a stock keeper's maximum) or
     * {@code NO_TANK_CRANE}. Server knowledge, never saved; one map lookup.
     */
    public Optional<NoJobReason> intakeWaitReason(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        return dispatch.fluidStationReason(rack);
    }

    /** {@link #intakeWaitReason(RackPosition)} for the intake at world position {@code pos}. */
    public Optional<NoJobReason> intakeWaitReasonAt(BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (layout == null)
            return Optional.empty();
        return rackAt(pos).flatMap(dispatch::fluidStationReason);
    }

    /**
     * Server: the fluid output at {@code rack} now orders under {@code now} instead of {@code old} (issue #77, ADR-094).
     * Every change that lowers what an output wants (a filter change, the stock tank taken out) gives it a fresh demand
     * id: the old one is no longer live, and a crane job working for it is cancelled, so a carrying crane pours its
     * fluid back into a bay instead of waiting at an output that no longer wants it. {@code old == null} registers an
     * output that has just loaded. The map is unsaved: every output registers itself again when it loads.
     */
    public void setFluidDemand(@Nullable UUID old, UUID now, RackPosition rack) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(rack, "rack");
        if (old != null && !old.equals(now))
            clearFluidDemand(old);
        liveFluidDemands.values().removeIf(rack::equals);
        liveFluidDemands.put(now, rack);
    }

    /** {@link #setFluidDemand} for the output at world position {@code pos}; only cancels {@code old} off the aisle. */
    public void setFluidDemandAt(@Nullable UUID old, UUID now, BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        Optional<RackPosition> rack = rackAt(pos);
        if (rack.isPresent()) {
            setFluidDemand(old, now, rack.get());
        } else if (old != null && !old.equals(now)) {
            clearFluidDemand(old);
        }
    }

    /**
     * Server: the Fluid Output at {@code pos} renewed its demand id from {@code old} to {@code now} while keeping its
     * pending fluid (its stock tank taken out or put back, or a data merge loading another id with pulses still pending;
     * issue #84, ADR-098 D8). Like {@link #setFluidDemandAt}, and the production orders started for the output follow it,
     * so they stay counted as made for it and no second order starts for the same pending fluid. The order of the steps
     * matters: (1) a pulse queued under {@code old} is read first and (2) its refusal dropped (the next evaluation under
     * {@code now} makes a fresh one); (3) the crane trips delivering to the output move to {@code now} as far as the
     * output still takes what they bring ({@link CraneDispatch#onOwnerRebound}), before (4) {@link #setFluidDemandAt}
     * ends {@code old} and cancels what is left of it: a trip that carries fluid made for the pending pulses must keep
     * counting as on its way, or the made fluid poured back into a bay counts for nobody and a second order starts;
     * (5) the orders are rebound; (6) the queued pulse is put back under {@code now} only after step 4, so ending
     * {@code old} cannot drop it.
     */
    public void rebindFluidDemandAt(UUID old, UUID now, BlockPos pos) {
        Objects.requireNonNull(old, "old");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(pos, "pos");
        boolean queued = pulsedFluidDemands.remove(old);
        fluidMakeRefusals.remove(old);
        if (!old.equals(now))
            rackAt(pos).flatMap(this::fluidOutputAt).ifPresent(station -> dispatch.onOwnerRebound(old, now,
                    (long) station.pendingMb() + station.refillMb()));
        setFluidDemandAt(old, now, pos);
        if (productionOrders.rebindBacking(old, now) > 0)
            setChanged();
        if (queued)
            pulsedFluidDemands.add(now);
    }

    /**
     * Server: the fluid output demand {@code id} is over (the output was broken, or its id renewed): it is no longer
     * live, and a crane job working for it is cancelled ({@code CraneDispatch#onOwnersCancelled}).
     */
    public void clearFluidDemand(UUID id) {
        Objects.requireNonNull(id, "id");
        liveFluidDemands.remove(id);
        fluidMakeRefusals.remove(id);
        dispatch.onOwnersCancelled(Set.of(id));
    }

    /**
     * Why the fluid of the output whose demand id is {@code demandId} cannot be made, as of its last make evaluation
     * (issue #84, ADR-098); empty while nothing refuses it. What the output's goggles show.
     */
    public Optional<FluidMakeRefusal> fluidMakeRefusalFor(UUID demandId) {
        return Optional.ofNullable(fluidMakeRefusals.get(Objects.requireNonNull(demandId, "demandId")));
    }

    /**
     * Millibuckets the open production orders backed by {@code demandId} still make of that output's demand fluid
     * (issue #84, ADR-098); 0 without a loaded output with a usable filter under that id.
     */
    public long fluidMakingMbFor(UUID demandId) {
        RackPosition rack = liveFluidDemands.get(Objects.requireNonNull(demandId, "demandId"));
        if (rack == null)
            return 0L;
        return fluidOutputDemandAt(rack).flatMap(output -> RestockRows.idOf(output.fluid()))
                .map(fluidId -> productionOrders.outstandingFor(demandId, fluidId)).orElse(0L);
    }

    /** The make evaluation (issue #84): stores the output's refusal or, with {@code null}, drops it. */
    void setFluidMakeRefusal(UUID demandId, @Nullable FluidMakeRefusal refusal) {
        Objects.requireNonNull(demandId, "demandId");
        if (refusal == null)
            fluidMakeRefusals.remove(demandId);
        else
            fluidMakeRefusals.put(demandId, refusal);
    }

    /**
     * Server: the Fluid Output whose demand id is {@code demandId} had a pulse with the make option on and pending
     * fluid (issue #84, ADR-098 D2). It is evaluated on this controller's next tick, once however many pulses came.
     */
    public void onFluidOutputPulse(UUID demandId) {
        Objects.requireNonNull(demandId, "demandId");
        if (level == null || level.isClientSide)
            return;
        pulsedFluidDemands.add(demandId);
    }

    /**
     * GameTests only (issue #84): how many Fluid Output make evaluations reached the planner since this was loaded (the
     * one-run retry above the ingredient bound is part of its evaluation and not counted again).
     */
    public int fluidMakePlanCountForTest() {
        return fluidMakePlans;
    }

    /** GameTests only (issue #84): the demand ids whose pulse waits for the next tick's evaluation, a copy. */
    public Set<UUID> queuedFluidOutputPulsesForTest() {
        return Set.copyOf(pulsedFluidDemands);
    }

    /** GameTests only (issue #84): the game time of the next rule tick ({@link #tickStockKeepers}). */
    public long nextStockRuleTickForTest() {
        return nextStockRuleTick;
    }

    /**
     * Drains the pulse queue (issue #84, ADR-098 D2, plan P7): every queued output that is still a live demand of this
     * warehouse is evaluated once ({@link #evaluateFluidOutputMake}), and its id is kept for this tick so the rule pass
     * skips it. Runs on every tick, right before the rule tick.
     */
    private void tickFluidOutputPulses(long now) {
        fluidMakeEvaluatedThisTick.clear();
        if (pulsedFluidDemands.isEmpty())
            return;
        List<UUID> pulsed = List.copyOf(pulsedFluidDemands);
        pulsedFluidDemands.clear();
        if (layout == null)
            return;
        List<FluidOutputDemandAt> outputs = null;
        for (UUID id : pulsed) {
            if (!liveFluidDemands.containsKey(id))
                continue;
            if (outputs == null)
                outputs = loadedFluidOutputs();
            Optional<FluidOutputDemandAt> output = outputs.stream()
                    .filter(candidate -> candidate.output().demandId().equals(id)).findFirst();
            if (output.isEmpty() || !fluidMakeEvaluatedThisTick.add(id))
                continue;
            // The ledgers per evaluation: an order started for one output changes what the next one sees.
            evaluateFluidOutputMake(output.get(), outputs, pourLedger(), fillLedger(), now, true);
        }
    }

    /**
     * The rule pass over the loaded outputs with the make option on (issue #84, ADR-098 D2, R8), from the rule tick right
     * after the keepers' restock pass: round robin from where the last pass ended its turn, each output evaluated
     * ({@link #evaluateFluidOutputMake}) unless the pulse queue already did in this tick, and the turn ends at the
     * <b>first output that reaches the planner</b>, started or refused. An output whose need is below 1 or that stops at
     * a cheap pre-check costs no planner run, so one pass runs at most one planner however many outputs are refused.
     * Refusals of loaded outputs without the option are dropped. One walk over the fluid output records.
     */
    private void tickFluidOutputMakes(long now) {
        if (layout == null || membership.fluidOutputs() == 0)
            return;
        List<FluidOutputDemandAt> outputs = loadedFluidOutputs();
        List<FluidOutputDemandAt> making = new ArrayList<>();
        for (FluidOutputDemandAt output : outputs) {
            if (output.output().makesFluid())
                making.add(output);
            else
                fluidMakeRefusals.remove(output.output().demandId());
        }
        if (making.isEmpty())
            return;
        int start = Math.floorMod(fluidMakeCursor, making.size());
        PourLedger<ItemKey, FluidKey, RackPosition> pours = null;
        FillLedger<ItemKey, FluidKey, RackPosition> fills = null;
        for (int step = 0; step < making.size(); step++) {
            int index = (start + step) % making.size();
            FluidOutputDemandAt output = making.get(index);
            fluidMakeCursor = index + 1;
            if (fluidMakeEvaluatedThisTick.contains(output.output().demandId()))
                continue;
            if (pours == null) {
                // Once per pass: until an output reaches the planner nothing is started, so nothing changes them.
                pours = pourLedger();
                fills = fillLedger();
            }
            if (evaluateFluidOutputMake(output, outputs, pours, fills, now, false))
                return;
        }
    }

    /**
     * Whether the Fluid Output {@code output} starts production of its fluid now, and does so (issue #84, ADR-098, plan
     * P8):
     * <ol>
     * <li>nothing unless its option is on and it needs no reclaim (its refusal is dropped);</li>
     * <li>its need ({@link FluidOutputNeed}, D3) from {@code pours} and {@code fills}; below 1 nothing starts and its
     * refusal is dropped;</li>
     * <li>for a pulse ({@code pulse}), an output refused less than one rule interval ago is left to the rule pass (P7),
     * so a fast redstone clock runs no more planners than the pass does;</li>
     * <li>the cheap pre-checks of D5 and P2 ({@link #fluidMakePreCheck}); a refusal is stored, no planner runs;</li>
     * <li>one chain ({@link #makeFluidFor(FluidDemandStation, FluidKey, long, ProductionPlanInput)}) for the need plus
     * the keeper reserve's gap, backed by the output's demand id (the planner clamps it to the bay room and the
     * ingredient bound, a shortened plan starts); when not even one run fits under the configured ingredient bound,
     * one run planned single level without it, as a keeper's fluid row does; a refusal is mapped by
     * {@link RestockRefusals#map} exactly as a keeper's fluid row maps it, a start drops the refusal.</li>
     * </ol>
     * Nothing is ever cancelled or trimmed here.
     * <p>
     * The reserve: {@code reserved} is {@code fluidStockRules().reserved(fluid)}, the very rule
     * {@code fluidStockRules().availableTo(AUTOMATION, ...)} applies in {@link #fluidAvailableToLine}: for every access
     * but {@code PLAYER} a rule holds its whole reserve back ({@code StockRule#availableTo}), and an output is
     * automation.
     *
     * @return whether the planner ran
     */
    private boolean evaluateFluidOutputMake(FluidOutputDemandAt output, List<FluidOutputDemandAt> outputs,
            PourLedger<ItemKey, FluidKey, RackPosition> pours, FillLedger<ItemKey, FluidKey, RackPosition> fills,
            long now, boolean pulse) {
        FluidDemandStation station = output.output();
        UUID id = station.demandId();
        if (!station.makesFluid() || station.needsReclaim()) {
            fluidMakeRefusals.remove(id);
            return false;
        }
        FluidKey fluid = output.fluid();
        Optional<String> fluidId = RestockRows.idOf(fluid);
        long laterOwed = owedByLaterOutputs(fluid, id, pours, outputs);
        FluidOutputNeed need = FluidOutputNeed.of(station.pendingMb(), pours.inFlight(id),
                fluidNetToLine(fluid, id, fills, pours, laterOwed),
                fluidId.map(productionOrders::outstandingRestockFluid).orElse(0L),
                fluidStockRules().reserved(fluid),
                fluidId.map(fluidKey -> productionOrders.outstandingFor(id, fluidKey)).orElse(0L));
        if (!need.starts()) {
            fluidMakeRefusals.remove(id);
            return false;
        }
        if (pulse) {
            FluidMakeRefusal last = fluidMakeRefusals.get(id);
            if (last != null && now - last.atTick() < Math.max(1, WareworksConfig.stockRuleIntervalTicks()))
                return false;
        }
        List<AislePattern> patterns = aislePatterns();
        List<AislePattern> own = fluidId.map(fluidKey -> patterns.stream()
                .filter(candidate -> candidate.pattern().producesFluid(fluidKey)).toList()).orElse(List.of());
        Optional<RestockOutcome> refused = fluidMakePreCheck(fluid, fluidId, own);
        if (refused.isPresent()) {
            setFluidMakeRefusal(id, new FluidMakeRefusal(refused.get(), Optional.empty(), now));
            return false;
        }
        ToLongFunction<ItemKey> ingredients = StockAvailability.of(stockRules(), StockAccess.AUTOMATION,
                availabilityLookup());
        ProductionPlanInput<ItemKey, RackPosition> input = productionPlanInput(patterns, ingredients,
                StockAccess.AUTOMATION);
        FluidMakeAttempt attempt = makeFluidFor(station, fluid, need.planMb(), input);
        if (attempt.promisedMb() < 1L && attempt.result()
                .filter(result -> result.refusedWith(PlanRefusal.TOO_MANY_INGREDIENT_ITEMS)).isPresent()) {
            // The planner already clamps a root to the bay room and to the bound; TOO_MANY_INGREDIENT_ITEMS means not
            // even one run fits under the configured bound. As a keeper's fluid row does (ADR-097), one run of the
            // fluid's own pattern is planned once more, single level and without the bound, so a server with a low
            // bound is not refused for ever. Part of the same evaluation: counted as one planner run.
            ProductionPlanInput<ItemKey, RackPosition> oneRun = productionPlanInput(patterns, ingredients,
                    PlanLimits.SINGLE_LEVEL, StockAccess.AUTOMATION);
            attempt = startFluidPlan(oneRun, fluid, Math.min(need.planMb(), FluidMakeBounds.minRunOutput(own)), id);
        }
        if (attempt.promisedMb() > 0L) {
            fluidMakeRefusals.remove(id);
        } else {
            setFluidMakeRefusal(id, fluidMakeRefusal(attempt, fluid, fluidId.orElseThrow(), own, input, now));
        }
        return attempt.result().isPresent();
    }

    /**
     * The cheap checks before a Fluid Output's fluid is planned (issue #84, ADR-098 D5, plan P2), in this order:
     * package mode, the fluid paused, the production queue full, no tank crane, no bay that takes the fluid, no intake a
     * tank crane reaches, only selector stations without a fluid return that make it (issue #91), and no pattern of the
     * aisle that makes it. Empty when the planner may run.
     */
    private Optional<RestockOutcome> fluidMakePreCheck(FluidKey fluid, Optional<String> fluidId,
            List<AislePattern> own) {
        if (PackageModeGate.enabled())
            return Optional.of(RestockOutcome.PACKAGE_MODE);
        if (fluidId.isPresent() && isFluidProductionPaused(fluidId.get()))
            return Optional.of(RestockOutcome.PAUSED);
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        if (productionOrders.isFull())
            return Optional.of(RestockOutcome.ORDERS_BUSY);
        if (!hasTankCrane())
            return Optional.of(RestockOutcome.NO_TANK_CRANE);
        if (madeFluidBayRoom(fluid) < 1L)
            return Optional.of(RestockOutcome.NO_FLUID_BAY);
        if (!madeFluidCollectable(fluid))
            return Optional.of(RestockOutcome.NO_FLUID_INTAKE);
        // Issue #91, R4: the only stations that make it are selector stations without a fluid return.
        if (own.isEmpty() && fluidsWithoutReturn().contains(fluid))
            return Optional.of(RestockOutcome.NO_FLUID_RETURN);
        // P2: the planner's own NO_PATTERN with nothing named maps to the same outcome, so the two cannot disagree.
        if (own.isEmpty())
            return Optional.of(RestockOutcome.NO_PATTERN);
        return Optional.empty();
    }

    /**
     * Why an attempt that started nothing was refused (D5, R7): a planner refusal read by {@link RestockRefusals#map}
     * as a keeper's fluid row reads it (the fluid's filled bucket as the row's key, the fluid's own patterns, the keeper
     * maximum against the smallest run), a plan the queue no longer took as {@code ORDERS_BUSY}.
     */
    private FluidMakeRefusal fluidMakeRefusal(FluidMakeAttempt attempt, FluidKey fluid, String fluidId,
            List<AislePattern> own, ProductionPlanInput<ItemKey, RackPosition> input, long now) {
        Optional<ProductionPlanResult<ItemKey, RackPosition>> result = attempt.result();
        if (result.isEmpty())
            return new FluidMakeRefusal(RestockOutcome.NO_PATTERN, Optional.empty(), now);
        if (result.get().accepted())
            return new FluidMakeRefusal(RestockOutcome.ORDERS_BUSY, Optional.empty(), now);
        FluidSupply<ItemKey> fluids = input.fluids();
        ItemKey rowKey = fluids.bucketOf(fluidId)
                .or(() -> ItemKey.fromStack(new ItemStack(fluid.getFluid().getBucket())))
                .orElseGet(() -> ItemKey.of(Items.BUCKET));
        boolean maximumBites = fluidStockRules().ruleFor(fluid).map(rule -> FluidMakeBounds.maximumBites(rule,
                fluidStockLevelsOf(fluid), FluidMakeBounds.minRunOutput(own))).orElse(false);
        List<ProductionPattern<ItemKey>> patterns = own.stream().map(AislePattern::pattern).toList();
        RestockPass.Result<ItemKey> mapped = RestockRefusals.map(result.get().refusal().orElseThrow(),
                result.get().about(), patterns, rowKey, fluids, true, maximumBites);
        return new FluidMakeRefusal(mapped.outcome(), mapped.missing(), now);
    }

    /** Whether {@code id} is the current demand id of a fluid output of this warehouse (issue #77). */
    public boolean isLiveFluidDemand(UUID id) {
        return liveFluidDemands.containsKey(id);
    }

    /**
     * From the registry: a player changed the store filter or the storage priority of the storage location at
     * {@code rack}. Re-reads <b>both</b> at once (one block entity lookup), so the next planning run already honours the
     * change; the inventory itself is not re-read, because its contents did not change
     * ({@code docs/warehouse-system.md} §3.1, ADR-021, ADR-028).
     */
    void onStorageFilterChanged(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return;
        if (membership.kindAt(rack).orElse(null) != LocationKind.STORAGE) {
            filters.remove(rack);
            return;
        }
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof StorageMember member && !blockEntity.isRemoved())
            filters.set(rack, AisleFilters.read(member));
    }

    /**
     * From the registry: a player changed a setting of the warehouse port at {@code rack} — its direction, its rank or
     * its redstone behaviour ({@code docs/warehouse-system.md} §3.2, M17, issue #12). Re-reads its policy at once (one
     * block entity lookup), so the next continuous pass and the next planning run already obey it.
     * <p>
     * A port that <b>stopped requesting</b> also loses what it still waits for: nothing may be delivered to a port that
     * no longer asks for anything, and the existing cancellation path aborts a crane job before its pick and reroutes
     * its items back into storage after it, so nothing is over-delivered either.
     */
    void onPortChanged(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return;
        // A port turned out of Request is no package door any more, and one turned into it may be one (M27, ADR-065 D9).
        doors.markDirty();
        if (membership.kindAt(rack).orElse(null) != LocationKind.OUTPUT) {
            forgetPort(rack);
            return;
        }
        if (!readPortAt(rack))
            return;
        if (!ports.at(rack).isRequesting() && cancelRequestsFor(layout.rackPos(rack)))
            setChanged();
    }

    /** The port at {@code rack} left the aisle, or is no longer a port: its policy and its collect state go with it. */
    private void forgetPort(RackPosition rack) {
        ports.remove(rack);
        collections.remove(rack);
        pendingCollections.remove(rack);
    }

    /**
     * Reads the policy of the warehouse port at {@code rack} straight from its block entity: the one lookup
     * {@link AislePorts} does per port that was never read into the cache. A warehouse <b>terminal</b> is an
     * {@link LocationKind#OUTPUT} member too (ADR-018) and carries no port settings, so it is recorded as the default
     * policy rather than left unread for ever.
     *
     * @return whether it could be read; while it cannot, the port keeps its unread mark and the default policy
     */
    private boolean readPortAt(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return false;
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return false;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null || blockEntity.isRemoved())
            return false;
        if (blockEntity instanceof WarehouseOutputBlockEntity port)
            ports.set(rack, port.portSettings(), port.filterKey());
        else
            ports.set(rack, PortSettings.DEFAULT, Optional.empty());
        // A port that stopped collecting keeps no collect state: an entry left behind would offer a snapshot of an
        // inventory nobody collects from any more (M18, issue #13). A port that started collecting is read at once, so
        // the very next planning run can use it instead of waiting a poll interval.
        if (!ports.at(rack).isCollecting()) {
            collections.remove(rack);
            pendingCollections.remove(rack);
        } else if (!collections.isRead(rack)) {
            pendingCollections.addUrgent(rack);
        }
        return true;
    }

    /**
     * Server: reads the inventory behind the collecting warehouse port at {@code rack} into {@link AisleCollections}
     * (M18, issue #13). The collect side of {@link #refreshLocation}.
     * <p>
     * It also resolves, in the same read and from the same {@code InventoryIdentifier} the stock index uses, whether that
     * inventory is one this aisle already counts as a storage location — the mistake a player makes by pointing a port at
     * the far side of a double chest that an interface already reads. Collecting from it is refused (§5, guard 3), and
     * because it is resolved <b>here</b> rather than per plan, it costs nothing in the planner and the port's goggles can
     * name it.
     *
     * @return whether a snapshot was taken; false if {@code rack} is no collecting port, or it or its inventory is not
     * loaded, or the inventory failed to read (the last read is kept in these cases)
     */
    private boolean refreshCollection(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return false;
        // M19: what a collecting port has pending is work only with the separate opt-in, so only then can a port poll
        // change the hold at all. Below the guards above and behind the opt-in on purpose: hinting unconditionally made
        // every port poll of every server pay an evaluation for a decision that was already NONE (M19 review).
        if (WareworksConfig.chunkLoadingEnabled() && WareworksConfig.maxCollectHoldAislesPerLevel() > 0)
            markChunkKeepDirty();
        if (membership.kindAt(rack).orElse(null) != LocationKind.OUTPUT || !ports.at(rack).isCollecting())
            return false;
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return false;
        if (!(level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port) || port.isRemoved()) {
            membership.markDirty(rack); // gone without a notification: probe it again
            return false;
        }
        BlockPos attached = port.attachedPos();
        if (!level.isLoaded(attached))
            return false;
        InventorySnapshot<ItemKey> snapshot;
        boolean ownStorage;
        Object identity;
        try {
            identity = inventoryIdentity(attached, port.facing());
            ownStorage = sharedInventories.holds(identity);
            snapshot = ownStorage ? InventorySnapshot.empty() : port.collectSnapshot();
            // Package mode (issue #40): a collecting port is an entrance, so the crane only ever sees the packages
            // behind it and loose items stay in the player's machine. Off, the snapshot is the one it always was.
            if (PackageModeGate.enabled())
                snapshot = snapshot.retaining(PackageModeGate::isPackage);
        } catch (RuntimeException e) {
            if (snapshotFailures.tryLog(level.getGameTime()))
                Wareworks.LOGGER.warn("Warehouse controller at {} could not read the inventory behind the port {}",
                        worldPosition, rack, e);
            return false;
        }
        pendingCollections.remove(rack);
        collections.set(rack, snapshot, level.getGameTime(), ownStorage, identity);
        return true;
    }

    /**
     * The aisle's accepting warehouse ports that will take items <b>right now</b> ({@code PlannerInput#ports}, M17,
     * issue #12): the cached accepting ports whose redstone gate is open, in index order.
     * <p>
     * This is where the whole policy is applied, so the planner only ever ranks what it is handed: the direction and the
     * rank come from the cache, the <b>signal</b> from the port's block state (one {@code getBlockState}, never cached, so
     * it cannot be stale) and the pulse token from the port's block entity — the only lookup here, and only for a port
     * that is in pulse mode at all. An aisle whose ports all request answers the empty list without touching the world,
     * which is what makes a warehouse without accepting ports plan exactly as it did before M17.
     */
    List<RackPosition> acceptingPorts() {
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        List<RackPosition> candidates = ports.acceptingPorts();
        if (candidates.isEmpty())
            return List.of();
        List<RackPosition> open = new ArrayList<>(candidates.size());
        for (RackPosition rack : candidates) {
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(WarehouseOutputBlock.POWERED))
                continue;
            PortSettings policy = ports.at(rack);
            boolean armed = policy.redstone() == PortRedstone.PULSE && isArmed(pos);
            if (policy.gateOpen(state.getValue(WarehouseOutputBlock.POWERED), armed))
                open.add(rack);
        }
        return open;
    }

    /**
     * The aisle's <b>collecting</b> warehouse ports that will hand items out <b>right now</b>
     * ({@code PlannerInput#collectSources}, M18, issue #13), in index order.
     * <p>
     * The whole policy is applied here, so the planner only ranks what it is handed. A port is a source only if all of
     * this holds:
     * <ul>
     * <li>its direction is {@code COLLECT} (from the cache, so a port this controller never read is <b>not</b> one —
     * "not read" never means "collect", the same safe asymmetry as M17);</li>
     * <li>its redstone gate is open right now: the signal from the block state (never cached, so it cannot be stale) and
     * the pulse token from the block entity — the only world lookup here, and only for a port in pulse mode;</li>
     * <li>its rack position and the inventory behind it are loaded;</li>
     * <li>the last read of that inventory found something <b>the port's own filter names</b>, and it is not an inventory
     * this aisle already indexes ({@link AisleCollections#hasItems}, which is one map read because a port's filter is one
     * item). A port whose machine holds only items it does not name is therefore no source at all, rather than a candidate
     * that spends a live extract on a certain refusal on every run (M18 review).</li>
     * </ul>
     * An aisle without a collecting port answers the empty list without touching the world at all: the cache is empty, so
     * the candidate list is, which is what makes a warehouse without them plan exactly as it did before M18.
     */
    List<RackPosition> collectSources() {
        if (level == null || level.isClientSide || layout == null || collections.isEmpty())
            return List.of();
        List<RackPosition> candidates = ports.collectingPorts();
        if (candidates.isEmpty())
            return List.of();
        List<RackPosition> open = new ArrayList<>(candidates.size());
        for (RackPosition rack : candidates) {
            if (!collections.hasItems(rack, ports.filterKeyAt(rack)))
                continue;
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(WarehouseOutputBlock.POWERED))
                continue;
            PortSettings policy = ports.at(rack);
            boolean armed = policy.redstone() == PortRedstone.PULSE && isArmed(pos);
            if (!policy.gateOpen(state.getValue(WarehouseOutputBlock.POWERED), armed))
                continue;
            // The inventory has to be loaded too, or the crane would travel there and wait; the port's own block entity
            // knows where it is, and it is already resolved because the snapshot was read through it.
            if (!(level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port) || port.isRemoved()
                    || !level.isLoaded(port.attachedPos()))
                continue;
            open.add(rack);
        }
        return open;
    }

    /** What the collecting port at {@code rack} may hand out, as of its last read ({@code PlannerInput#collectBuffers}). */
    InventorySnapshot<ItemKey> collectBuffer(RackPosition rack) {
        return collections.snapshotOf(rack);
    }

    /** How many warehouse ports of this aisle collect items out of a machine (M18), for the goggles and the displays. */
    public int collectingPortCount() {
        return ports.collectingCount();
    }

    /**
     * Whether the port at {@code rack} collects (M18, issue #13). Asked by {@code CraneDispatch#rerouteOutputs}: a
     * collecting port is <b>no delivery target at all</b>, so it must not even be offered to a retrieve reroute — its
     * context refuses every insertion anyway, but offering it would spend a live simulation on a certain refusal.
     */
    boolean isCollectingPort(RackPosition rack) {
        return ports.at(rack).isCollecting();
    }

    /**
     * Items the last read of the inventory behind the collecting port at the world position {@code portPos} found
     * <b>that the port may fetch</b>, for that port's own goggle line; 0 for anything that is no collecting port of this
     * aisle (M18, issue #13).
     * <p>
     * Filtered by the port's own filter, so the "Ready: N" line counts what the next collect job may work with and never
     * contradicts the "Collects: X" line above it (M18 review).
     */
    public long collectableAt(BlockPos portPos) {
        Objects.requireNonNull(portPos, "portPos");
        if (layout == null)
            return 0L;
        return rackAt(portPos).map(rack -> collections.totalAt(rack, ports.filterKeyAt(rack))).orElse(0L);
    }

    /**
     * Why the warehouse did not take what waits behind the collecting port at the world position {@code portPos}, for that
     * port's own goggle line; empty while it has no such answer (M18 review).
     * <p>
     * It is the aisle's last planning reason, narrowed to the answers a collect plan produces about the <b>warehouse</b>
     * ({@link NoJobReason#refusesCollecting()}) and only while this port really has something ready. A planning run that
     * produced a job clears the reason, so a port that is being served never shows one. Two map reads, no world access:
     * this is asked while a player looks at the port through goggles.
     */
    public Optional<NoJobReason> collectRefusalAt(BlockPos portPos) {
        Objects.requireNonNull(portPos, "portPos");
        if (layout == null)
            return Optional.empty();
        Optional<NoJobReason> reason = lastPlanReason().filter(NoJobReason::refusesCollecting);
        if (reason.isEmpty())
            return Optional.empty();
        return rackAt(portPos)
                .filter(rack -> collections.hasItems(rack, ports.filterKeyAt(rack))).isPresent()
                ? reason : Optional.empty();
    }

    /**
     * Whether the port at the world position {@code portPos} is pointed at an inventory this aisle already counts as a
     * storage location, so collecting from it is refused (§5, guard 3) — the one line a player needs to see to understand
     * why their port does nothing (M18, issue #13).
     */
    public boolean collectsFromOwnStorage(BlockPos portPos) {
        Objects.requireNonNull(portPos, "portPos");
        return layout != null && rackAt(portPos).map(collections::isOwnStorage).orElse(false);
    }

    private boolean isArmed(BlockPos pos) {
        return level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port && !port.isRemoved()
                && port.isArmed();
    }

    /**
     * The signed rank of the warehouse port at {@code rack} ({@code PlannerInput#portRank}, M17): negative an overflow,
     * positive a diversion, 0 a requesting port — and 0 is also the answer for a port this controller has not read, which
     * is why an unresolved port can never receive anything.
     */
    int portRankAt(RackPosition rack) {
        return ports.rankAt(rack);
    }

    /** How many warehouse ports of this aisle accept items instead of requesting them (M17), for the goggles. */
    public int acceptingPortCount() {
        return ports.acceptingCount();
    }

    /**
     * A store job was planned into the accepting port at {@code rack}: an unused rising edge of a port in pulse mode is
     * spent now, so "one action per edge" means one trip (M17). Continuous ports hold no token, so this is a no-op for
     * them.
     */
    void onPortSelected(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return;
        BlockPos pos = layout.rackPos(rack);
        if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port
                && !port.isRemoved())
            port.consumeArmed();
    }

    /**
     * Tops up the aisle's <b>continuous requesting ports</b> ({@code docs/warehouse-system.md} §3.2, M17): a port whose
     * redstone behaviour is not a single pulse submits again as soon as it waits for nothing at all, so a machine stays
     * supplied without a clock and never more than one trip is promised at a time. A request can only be re-submitted
     * once the previous one closed, which nothing but a pass like this can notice.
     * <p>
     * Cost: nothing at all for an aisle whose ports are plain outputs, because the cache is then empty. Otherwise one
     * {@code isLoaded} and one {@code getBlockState} per continuous port — the redstone signal is read from the block
     * state and never cached, so it cannot be stale — and one block entity lookup only for a port that really submits. A
     * refused port is backed off for {@code retryTicks}, so an item that is out of stock cannot make it spin.
     */
    private void tickPorts(long now) {
        for (RackPosition rack : ports.unreadPorts())
            readPortAt(rack);
        pollCollectingPorts(now);
        for (RackPosition rack : ports.continuousRequests()) {
            if (!ports.isDue(rack, now))
                continue;
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(WarehouseOutputBlock.POWERED)
                    || !ports.at(rack).gateOpen(state.getValue(WarehouseOutputBlock.POWERED), false))
                continue;
            if (!requests.requestsFor(pos).isEmpty())
                continue;
            if (!(level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port) || port.isRemoved())
                continue;
            Optional<RequestResult> result = port.submitIfIdle();
            if (result.isPresent() && !result.get().isAccepted())
                ports.backOffUntil(rack, now + Math.max(1, WareworksConfig.retryTicks()));
            else
                ports.clearBackOff(rack);
        }
    }

    /**
     * Queues a read of the inventory behind every <b>gated-open collecting</b> port whose last read is older than
     * {@code collectPollIntervalTicks} ({@code docs/warehouse-system.md} §3.2.4, M18, issue #13).
     * <p>
     * This is what covers the machines that change their inventory <b>without</b> firing a neighbour-change hint — a
     * furnace's result slot, several Create blocks — which is the same problem the warehouse interface answers with its
     * clean-summary refresh. A collect can therefore lag by up to {@code collectPollIntervalTicks + dispatchIntervalTicks};
     * the alternative is a per-tick scan, which the hard rules forbid.
     * <p>
     * Cost: nothing at all for an aisle without a collecting port (the cache is empty, so the list is), and otherwise one
     * {@code isLoaded} plus one {@code getBlockState} per collecting port per pass — the cost the continuous-request pass
     * already pays — plus one block entity lookup only for a port in pulse mode. The reads themselves are
     * <b>background</b>, so a hint always overtakes a poll, and they share the one {@code maxSnapshotsPerTick} budget with
     * the stock index.
     */
    private void pollCollectingPorts(long now) {
        List<RackPosition> collecting = ports.collectingPorts();
        if (collecting.isEmpty())
            return;
        long interval = Math.max(1, WareworksConfig.collectPollIntervalTicks());
        for (RackPosition rack : collecting) {
            if (!collections.isStale(rack, now, interval) || pendingCollections.contains(rack))
                continue;
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(WarehouseOutputBlock.POWERED))
                continue;
            PortSettings policy = ports.at(rack);
            boolean armed = policy.redstone() == PortRedstone.PULSE && isArmed(pos);
            // A port whose gate is shut costs nothing at all: "off means off" holds for the reading, not only for the
            // planning, so a switched-off port never touches its machine's inventory.
            if (policy.gateOpen(state.getValue(WarehouseOutputBlock.POWERED), armed))
                pendingCollections.addBackground(rack);
        }
    }

    /**
     * Server: re-reads one storage location into the stock index now (after a transfer, or on demand). If another
     * location reads the same inventory, the counts are stored for the location that counts it
     * ({@link #sharedInventoryOf}).
     *
     * @return whether a snapshot was taken; false if {@code rack} is no storage location, it or its inventory is not
     * loaded, or the inventory failed to read (the last counts are kept in these cases)
     */
    public boolean refreshLocation(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        if (level == null || level.isClientSide || layout == null)
            return false;
        if (membership.kindAt(rack).orElse(null) != LocationKind.STORAGE)
            return false;
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return false;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof StorageMember member) || blockEntity.isRemoved()) {
            membership.markDirty(rack); // gone without a notification: probe it again
            return false;
        }
        // The store settings are refreshed here as well: this is every path on which the controller already resolves the
        // member (join, content hint, round robin, after a transfer, load verification), and they have to be known even
        // when the attached inventory is not loaded (ADR-021, ADR-028, M28).
        filters.set(rack, AisleFilters.read(member));
        // And the fluid, on the same path and for the same reason (M30 step 10, D10): a fluid bay IS its own tank, so
        // its contents are readable the moment the member resolves and need none of the checks below, which are about
        // an inventory that stands somewhere else. Every other storage member answers the empty map, so this line
        // costs a warehouse without a fluid bay one virtual call per read and changes nothing about it.
        //
        // Keyed by the location itself and never by the shared-inventory canonical: a bay answers no item capability
        // at all (D3), so no two locations can ever count one tank.
        //
        // No setChanged() for a change here, deliberately, which is one of the two places this index differs from the
        // item one: it is not saved (see the field), so there is nothing to write — and a Mechanical Pump filling a
        // bay reports a change several times a second, so marking the chunk dirty for it would be pure churn.
        //
        // The other difference: a location holding no fluid is REMOVED rather than restored with no counts, so the
        // fluid index holds the warehouse's fluid bays and nothing else. The item index keeps every storage location
        // on purpose, because occupiedLocations() compares the ones in use against the ones counted; nothing asks the
        // fluid index how many locations a warehouse has, and an entry per chest would be a map entry per location for
        // a number nobody reads. What it is asked is how many bays hold fluid (occupiedStorageLocationCount), and with
        // every empty bay removed that is exactly its own occupied count.
        Map<FluidKey, Long> carried = member.fluidStock();
        if (carried.isEmpty())
            fluidStock.remove(rack);
        else
            fluidStock.restore(rack, carried);
        BlockPos attached = member.attachedPos();
        if (!level.isLoaded(attached))
            return false;
        InventorySnapshot<ItemKey> snapshot;
        Object identity;
        try {
            identity = inventoryIdentity(member, attached);
            snapshot = member.snapshot();
        } catch (RuntimeException e) {
            if (snapshotFailures.tryLog(level.getGameTime()))
                Wareworks.LOGGER.warn("Warehouse controller at {} could not read storage location {}", worldPosition,
                        rack, e);
            return false;
        }
        pendingSnapshots.remove(rack);
        boolean newLocation = !stock.contains(rack);
        SharedInventories.Assignment<RackPosition> assignment = sharedInventories.assign(rack, identity);
        // Fresh contents: a remembered live refusal of this inventory may no longer hold.
        dispatch.forgetRefusals(rack);
        dispatch.forgetRefusals(assignment.canonical());
        assignment.promoted().ifPresent(promoted -> handOver(rack, promoted));
        boolean changed;
        if (assignment.canonical().equals(rack)) {
            changed = stock.update(rack, snapshot);
        } else {
            // Another location counts this inventory: this one keeps no counts of its own.
            changed = stock.restore(rack, Map.of());
            changed |= stock.update(assignment.canonical(), snapshot);
        }
        if (assignment.identityChanged())
            queueOtherReaders(layout, rack, identity);
        if (changed || newLocation)
            setChanged();
        return true;
    }

    /**
     * Create's identifier of the inventory at {@code attached} as seen from the member (a double chest and every block
     * of an item vault share one), or the position for inventories Create does not identify.
     */
    private Object inventoryIdentity(StorageMember member, BlockPos attached) {
        return inventoryIdentity(attached, member.facing().getOpposite());
    }

    /**
     * The same identity for a position and the face of that block which touches the member reading it, so a storage
     * location and a <b>collecting</b> warehouse port resolve one double chest to the <b>same</b> identity however they
     * face (M18, issue #13) — which is what makes "a port never collects from an inventory this aisle counts" an identity
     * comparison rather than a position comparison.
     */
    private Object inventoryIdentity(BlockPos attached, Direction attachedFace) {
        InventoryIdentifier identifier = InventoryIdentifier.get(level, new BlockFace(attached, attachedFace));
        return identifier != null ? identifier : attached.immutable();
    }

    /**
     * A location read a multi-block inventory for the first time or after a change: other storage locations of this
     * aisle that are attached to a block of that inventory, but still count it as something else, are read again soon,
     * so the inventory is not counted twice until the round robin reaches them. Position arithmetic only, no block
     * reads.
     * <p>
     * It walks this aisle's own storage records (at most 2 · (L+1) · H) and asks the identifier whether it contains
     * their inventory face, rather than enumerating the inventory's blocks: a Create item vault of 16 × 16 × 16 blocks
     * cost 8192 containment tests with two fresh block positions each, in a single tick, for every location that
     * reported a new identity (M5 release review). Because the aisle is the bound now, the old 4096-block cap is gone,
     * so very large vaults are handled as well.
     */
    private void queueOtherReaders(WarehouseLayout current, RackPosition rack, Object identity) {
        if (!(identity instanceof InventoryIdentifier identifier))
            return; // a bare position identifies exactly one block: no other location can read it as something else
        for (LocationRecord record : membership.records(LocationKind.STORAGE)) {
            RackPosition other = record.position();
            if (other.equals(rack) || identity.equals(sharedInventories.identityOf(other).orElse(null)))
                continue;
            Direction side = current.sideDirection(other);
            if (identifier.contains(new BlockFace(current.rackPos(other).relative(side), side.getOpposite())))
                pendingSnapshots.addUrgent(other);
        }
    }

    /** {@code promoted} now counts the inventory {@code from} counted: it takes over the counts until it is read. */
    private void handOver(RackPosition from, RackPosition promoted) {
        stock.restore(promoted, stock.countsAt(from));
        pendingSnapshots.addUrgent(promoted);
    }

    // --- production (M11, ADR-024) --------------------------------------------------------------------------------

    /**
     * One pattern of one production station of this aisle, with the pattern slot it is in: the slot narrows a filter
     * cell's candidates to what a Crafter at that station takes (ADR-082).
     */
    public record AislePattern(RackPosition station, int slot, ProductionPattern<ItemKey> pattern) {
    }

    /** The production station records of this aisle. */
    public List<LocationRecord> productionStations() {
        return membership.records(LocationKind.PRODUCTION);
    }

    /**
     * Every complete pattern of every loaded production station of this aisle, with the station it belongs to.
     * <p>
     * Read live (one block entity lookup per production station), not cached: an aisle has a handful of them, the
     * patterns live in the stations themselves, and this is only asked when a request arrives or a terminal screen
     * refreshes — never per tick and never per planner candidate.
     * <p>
     * It also tells the filter cache which filters the stations hold, in aisle order and from every slot, complete or not
     * ({@link FilterMatchCache#retain}), so the cache keeps exactly the aisle's filters and never evicts one in use.
     */
    public List<AislePattern> aislePatterns() {
        // Package mode (issue #40, design R-PR-1): the warehouse makes nothing new, so no "make" offer, no makeable cell,
        // no chain and no restock plan appears anywhere. The patterns stay in the stations, untouched.
        if (PackageModeGate.enabled())
            return List.of();
        return stationPatterns();
    }

    /**
     * {@link #aislePatterns()} whatever package mode says: what the stations hold. Only for telling a player why
     * nothing is made ({@link #packageModeWouldMake}), never for planning.
     */
    private List<AislePattern> stationPatterns() {
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        List<AislePattern> found = new ArrayList<>();
        Set<ItemKey> filters = new LinkedHashSet<>();
        for (LocationRecord record : membership.records(LocationKind.PRODUCTION)) {
            BlockPos pos = layout.rackPos(record.position());
            if (!level.isLoaded(pos))
                continue;
            if (level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station && !station.isRemoved()) {
                // Issue #91, R4: a LOCAL selector station without a ready fluid return makes no fluid, so its fluid
                // patterns are not offered (the terminal, keeper rows, Fluid Outputs and chains never plan them).
                boolean noFluidReturn = lacksFluidReturn(station);
                for (WarehouseProductionBlockEntity.SlotPattern slot : station.activeSlots()) {
                    if (noFluidReturn && slot.pattern().makesFluid())
                        continue;
                    found.add(new AislePattern(record.position(), slot.slot(), slot.pattern()));
                }
                ProductionPatterns patterns = station.patterns();
                for (int slot = 0; slot < patterns.size(); slot++)
                    filters.addAll(patterns.filterGroups(slot).keySet());
            }
        }
        filterMatches.retain(filters);
        return List.copyOf(found);
    }

    /** This aisle's filter cache (ADR-082); for the scale GameTest. */
    public FilterMatchCache filterMatches() {
        return filterMatches;
    }

    /**
     * The item keys this aisle can produce, whether or not the ingredients are in stock. A terminal marks them as
     * producible even at zero stock, so a player sees what this warehouse could make for them.
     */
    public Set<ItemKey> producibleKeys() {
        Set<ItemKey> keys = new LinkedHashSet<>();
        for (AislePattern candidate : aislePatterns())
            candidate.pattern().itemResult().ifPresent(result -> keys.add(result.key())); // a fluid is no key (#82)
        return keys;
    }

    /**
     * The fluids this aisle can make (issue #82, ADR-096): the fluid results of its production patterns, whether or not
     * the ingredients are in stock, less the fluids the safety stop holds. A terminal keeps a cell for them even at
     * 0 mB and offers to make what the bays lack ({@link #requestFill}). A fluid this installation does not know is left
     * out.
     */
    public Set<FluidKey> producibleFluids() {
        Set<FluidKey> fluids = new LinkedHashSet<>();
        for (AislePattern candidate : aislePatterns()) {
            candidate.pattern().fluidResult().filter(cell -> !fluidPauses.containsKey(cell.fluid()))
                    .flatMap(cell -> PatternFluids.resolve(cell.fluid()))
                    .ifPresent(fluid -> fluids.add(FluidKey.of(fluid)));
        }
        return fluids;
    }

    /**
     * How many items of {@code key} this aisle could produce <b>right now</b>: the best single pattern, paid for with
     * the ingredients that are available (stage 1, {@link ProduciblePlanner} — an ingredient that is itself only
     * producible counts for nothing). 0 when no pattern makes it, nothing is left to pay with, or the order cap is
     * reached, because no further order could be started for it either.
     */
    public long producibleAmount(ItemKey key) {
        Objects.requireNonNull(key, "key");
        if (level == null || level.isClientSide || layout == null)
            return 0L;
        return producibleAmount(key, aislePatterns(), availabilityLookup());
    }

    /**
     * {@link #producibleAmount(ItemKey)} against patterns and an availability function the caller has already built,
     * so one request does not resolve every production station's block entity again for each question it asks.
     */
    private long producibleAmount(ItemKey key, List<AislePattern> patterns, ToLongFunction<ItemKey> available) {
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        if (productionOrders.isFull())
            return 0L;
        IngredientChoices<ItemKey> choices = ingredientChoices(patterns, available);
        FluidSupply<ItemKey> fluids = fluidSupplyFor(patterns, StockAccess.PLAYER);
        long best = 0L;
        for (AislePattern candidate : patterns) {
            if (candidate.pattern().produces(key))
                best = Math.max(best, ProduciblePlanner.producibleAmount(candidate.pattern(), available, choices,
                        fluids, fluidRoutesAt(fluids, candidate.station())));
        }
        return best;
    }

    /**
     * What may pay for the filter cells of {@code patterns} (ADR-082), for a caller whose items are worth
     * {@code available}: built once per click or pass, and {@link IngredientChoices#none()} when no pattern has a filter
     * cell, so an aisle without filters pays nothing for the question. The free stock that ranks a filter's candidates is
     * the warehouse's own automation's ({@link StockAccess#AUTOMATION}), above every reserve.
     *
     * @param patterns the very pattern objects the planner is then given; the candidates are narrowed by identity
     */
    IngredientChoices<ItemKey> ingredientChoices(List<AislePattern> patterns, ToLongFunction<ItemKey> available) {
        if (level == null || level.isClientSide || layout == null)
            return IngredientChoices.none();
        boolean any = false;
        for (AislePattern candidate : patterns)
            any |= candidate.pattern().hasChoices();
        if (!any)
            return IngredientChoices.none();
        ToLongFunction<ItemKey> free = StockAvailability.of(stockRules(), StockAccess.AUTOMATION,
                availabilityLookup());
        return new AisleChoices(level, filterMatches, stock.readOnlyView(), dispatch.relocationsByKey().keySet(),
                patterns, available, free, this::productionStationAt);
    }

    /** The loaded production station at rack position {@code rack} of this aisle, if there is one. */
    Optional<WarehouseProductionBlockEntity> productionStationAt(RackPosition rack) {
        if (level == null || layout == null)
            return Optional.empty();
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return Optional.empty();
        return level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station && !station.isRemoved()
                ? Optional.of(station) : Optional.empty();
    }

    /**
     * {@link #availableStock} for <b>many</b> keys at once: the two scans it does per key — the open requests and the
     * ingredients the open orders promised — are each collected into one map here, so a caller that asks for every
     * ingredient of every pattern costs two map lookups per key instead of two passes over the queue and the orders.
     * This is the same reason {@link #remainingRequestedByKey} exists, applied to the production side as well.
     * <p>
     * The snapshot is taken once and stays fixed for the caller's pass, which is also what makes it consistent: a
     * producible amount computed half against one state of the queue and half against another is nobody's answer.
     */
    private ToLongFunction<ItemKey> availabilityLookup() {
        Map<ItemKey, Long> requested = itemPromisedByKey();
        Map<ItemKey, Long> ingredients = productionOrders.outstandingIngredientsByKey();
        ReservationView<ItemKey, RackPosition> reservations = dispatch.reservations();
        // Relocated items are added back exactly as in availableStock (issue #46): a tidy-up never hides stock.
        return key -> reservations.availableStock(key,
                RelocationStock.counted(stock.count(key), dispatch.relocatingInFlight(key)),
                requested.getOrDefault(key, 0L) + ingredients.getOrDefault(key, 0L));
    }

    /**
     * How many items of <b>every</b> producible key this aisle could make right now, in one pass over its patterns.
     * <p>
     * It answers exactly what {@link #producibleAmount} answers per key, and exists because the callers that need it
     * need it for many keys at once: a terminal's stock snapshot marks every producible key and reports how much of it
     * could be ordered ({@code docs/warehouse-system.md} §3.4.2). Asking per key would resolve the production stations'
     * block entities again for every key. A key with no ingredients left is present with <b>0</b>, because the terminal
     * still offers it — "can be made here" and "can be made now" are different statements.
     */
    public Map<ItemKey, Long> producibleAmounts() {
        List<AislePattern> patterns = aislePatterns();
        if (patterns.isEmpty())
            return Map.of();
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        // With the order cap reached nothing can be started, so nothing is producible right now, whatever is in stock.
        boolean full = productionOrders.isFull();
        Map<ItemKey, Long> amounts = new LinkedHashMap<>();
        ToLongFunction<ItemKey> available = availabilityLookup();
        IngredientChoices<ItemKey> choices = full ? IngredientChoices.none() : ingredientChoices(patterns, available);
        FluidSupply<ItemKey> fluids = full ? FluidSupply.none() : fluidSupplyFor(patterns, StockAccess.PLAYER);
        for (AislePattern candidate : patterns) {
            // A pattern that makes a fluid has no item amount; the terminal's fluid rows answer it (issue #82).
            if (candidate.pattern().makesFluid())
                continue;
            long amount = full ? 0L
                    : ProduciblePlanner.producibleAmount(candidate.pattern(), available, choices, fluids,
                            fluidRoutesAt(fluids, candidate.station()));
            // Two patterns for one item do not add up: the best single one is what is certainly reachable (§3.5.2).
            amounts.merge(candidate.pattern().result().key(), amount, Math::max);
        }
        return amounts;
    }

    /** The production orders of this aisle, open and recently finished, in creation order. */
    public List<ProductionOrder<ItemKey, RackPosition>> productionOrders() {
        return productionOrders.all();
    }

    /**
     * The production order {@code id} of <b>this</b> aisle, if it has one. A cancellation from a screen is checked
     * against this before anything happens, so a crafted payload cannot reach into another aisle's orders
     * ({@code docs/warehouse-system.md} §3.4.2, §3.5).
     */
    public Optional<ProductionOrder<ItemKey, RackPosition>> productionOrder(UUID id) {
        return id == null ? Optional.empty() : productionOrders.get(id);
    }

    /**
     * Server: a Warehouse Crafter Feeder laid a batch of order {@code orderId}'s ingredients into its Crafter or saw a
     * run crafted (issue #34, ADR-067). Neither changes a count the order keeps, but both are a machine working on it, so
     * its timeout starts over. Only the deadline moves, and deadlines are never saved, so the controller is not marked
     * dirty for it.
     */
    public void onCrafterFeederProgress(UUID orderId) {
        if (orderId == null || level == null || level.isClientSide)
            return;
        productionOrders.touch(orderId, level.getGameTime(), productionTimeoutTicks());
    }

    /**
     * Server: a Warehouse Crafter Feeder took the last batch of order {@code orderId}'s ingredients out of its station
     * (issue #34, ADR-067), so the order waits for its result now — the same step the dispatch cadence takes for any
     * machine once the station holds none of the order's ingredients ({@link #tickProductionOrders}). Said directly,
     * because a second order of the same items at the same station would keep that generic rule from ever seeing it.
     */
    public void onCrafterFeederTookIngredients(UUID orderId) {
        if (orderId == null || level == null || level.isClientSide)
            return;
        if (productionOrders.ingredientsTaken(orderId, level.getGameTime(), productionTimeoutTicks()).isPresent())
            setChanged();
    }

    /** The open production orders of this aisle. */
    public List<ProductionOrder<ItemKey, RackPosition>> openProductionOrders() {
        return productionOrders.open();
    }

    /**
     * How many production orders of this aisle are open: the number the goggles show as "Production orders" and the
     * "Warehouse Number" display source reads (issue #32). A walk over the order book in memory, never over the world.
     */
    public int openProductionOrderCount() {
        return productionOrders.openCount();
    }

    /** The production orders of the station at the world position {@code station}. */
    public List<ProductionOrder<ItemKey, RackPosition>> productionOrdersAt(BlockPos station) {
        Objects.requireNonNull(station, "station");
        if (layout == null)
            return List.of();
        return rackAt(station).map(productionOrders::ordersFor).orElse(List.of());
    }

    /**
     * The ingredients the open production orders still owe their stations, for the planner
     * ({@code PlannerInput#supplies}). Only orders that are still collecting ingredients contribute, and only at
     * stations this aisle really records.
     * <p>
     * <b>An order that is waiting for a step of its own plan contributes nothing at all</b> (M20, ADR-032): not one of
     * its lines, not even the ones the racks could pay for right now. This is the safety property of a chain. A machine
     * cannot run on a partial set, but a funnel or a Mechanical Arm will happily push half a run into it, and a chain
     * that then fails has left half-sets of ingredients in several machines with nothing to show for them — which is
     * exactly what turns a deep chain into a deep loss ({@code docs/warehouse-system.md} §3.5.4). Waiting also makes the
     * blocked state truthful, and it makes two steps of one plan at the same station strictly sequential.
     * <p>
     * It costs one {@link ProductionOrders#hasOpenChildren} per open order — a lookup per ingredient line, bounded by
     * {@code maxProductionOrders} — and nothing at all in an aisle whose orders are all single level.
     */
    public List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> supplyNeeds() {
        if (level == null || level.isClientSide || layout == null || productionOrders.isEmpty())
            return List.of();
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> needs = new ArrayList<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.state() != ProductionOrderState.WAITING_FOR_INGREDIENTS
                    || membership.kindAt(order.station()).orElse(null) != LocationKind.PRODUCTION)
                continue;
            if (productionOrders.hasOpenChildren(order.id()))
                continue;
            // A Recipe Selector station lets only the orders of its line's result fetch (ADR-085, design §5.3, I2): -1
            // is an ordinary order, 0 is "not now", anything else the runs it may fetch for (a probe fetches one).
            int admission = selectors.admission(order);
            if (admission == 0)
                continue;
            // The fluid lines first (issue #55, ADR-089): a crane that can fetch the water of an order is sent for it
            // before the iron, so a station is never fed items whose fluid cannot come.
            List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> items = new ArrayList<>();
            for (SupplyLine<ItemKey> line : order.lines()) {
                int remaining = admission < 0 ? line.remaining()
                        : SelectorStations.remainingUnderCap(order, line, admission);
                if (remaining < 1)
                    continue;
                // A tank line (issue #70, ADR-093) asks in millibuckets for a pour trip; its route was saved with it.
                PlannerInput.SupplyNeed<ItemKey, RackPosition> need = new PlannerInput.SupplyNeed<>(line.id(),
                        line.key(), remaining, order.station(), line.isFluid(), line.route());
                if (line.isFluid())
                    needs.add(need);
                else
                    items.add(need);
            }
            needs.addAll(items);
        }
        return List.copyOf(needs);
    }

    /**
     * Whether {@code id} names something a crane job can still be working for: an open retrieval request, or an
     * ingredient line of an open production order that still needs items. The dispatch detaches a job's reservations
     * from an owner this answers false for.
     */
    public boolean hasOpenJobOwner(UUID id) {
        Objects.requireNonNull(id, "id");
        // A fluid output's live demand id (issue #77, ADR-094): a delivery that poured only part of its fluid into a full
        // released tank stays attached and waits, as a retrieve does at a full output.
        return requests.get(id).isPresent() || productionOrders.hasOpenLine(id) || liveFluidDemands.containsKey(id);
    }

    /**
     * Server: cancels production order {@code id}. Its ingredients stop being promised; ingredients a machine already
     * took are <b>not</b> recovered ({@code docs/warehouse-system.md} §3.5), and the request that waited for the
     * result gets the unproduced amount back instead of waiting for ever.
     * <p>
     * <b>Cancelling one order of a production plan ends the whole plan</b> (M20, ADR-032): an order above it is waiting
     * for something that will never be made, and an unfinished order below it is making something nobody will use. What
     * that costs is bounded by the same rule everywhere — what a machine already swallowed is gone and is reported, what
     * is still in the racks stays there, and an order whose ingredients are already at a machine is left running so its
     * product still comes back ({@link #failProductionPlan}).
     */
    public Optional<ProductionOrder<ItemKey, RackPosition>> cancelProductionOrder(UUID id) {
        if (level == null || level.isClientSide)
            return Optional.empty();
        Optional<ProductionOrder<ItemKey, RackPosition>> before = productionOrders.get(id);
        Optional<ProductionOrder<ItemKey, RackPosition>> cancelled = productionOrders.cancel(id, level.getGameTime(),
                productionTimeoutTicks());
        cancelled.ifPresent(order -> {
            // An engaged Recipe Selector order is trimmed, not ended (ADR-085, design §5.5): it is still open.
            if (order.isOpen())
                onProductionOrderTrimmed(before.orElse(order), order);
            else
                onProductionOrderEnded(order);
            setChanged();
        });
        return cancelled;
    }

    /**
     * An engaged Recipe Selector order was trimmed to the whole runs it has handed over (ADR-085, design §5.5): it
     * fetches nothing more, so a crane fetching for it aborts before the pick or takes what it holds back into storage,
     * and the request it backs gets back what the order no longer promises. It stays open until its products are back,
     * so its station's line does not switch while they are in it.
     */
    private void onProductionOrderTrimmed(ProductionOrder<ItemKey, RackPosition> before,
            ProductionOrder<ItemKey, RackPosition> after) {
        cancelSupplyJobsOf(after);
        selectors.invalidate();
        long released = before.promisedToRequest() - after.promisedToRequest();
        if (released > 0L)
            after.backingRequest().ifPresent(request -> reduceRequestForShortfall(request,
                    (int) Math.min(Integer.MAX_VALUE, released)));
        setChanged();
        markChunkKeepDirty();
        if (after.state() == ProductionOrderState.COMPLETE)
            onProductionOrderFinished(after);
    }

    /** A production station was broken or replaced: its orders can never finish, so they are cancelled. */
    public void onProductionStationRemoved(BlockPos station) {
        Objects.requireNonNull(station, "station");
        if (layout == null)
            return;
        rackAt(station).ifPresent(this::cancelProductionOrdersAt);
    }

    /**
     * A player edited the patterns of the production station at {@code station} (issue #70, ADR-093): an open order
     * there whose tank line still waits for a fluid that no complete pattern of the station <b>with the order's result</b>
     * names any more can never be made as it was planned. The edit does not end it at once: the station is marked, and
     * only when its patterns have not named that fluid for {@link #PATTERN_FLUID_GRACE_TICKS}
     * ({@link #settleFluidPatternMarks}) is the order cancelled like any other order. A pour crane carrying for it then
     * pumps what it holds back into a bay ({@code CraneDispatch#onOwnersCancelled}), and nothing more is pumped for it.
     * So a fluid cell cleared and set again (one packet each) keeps the order, while another pattern of the station
     * using the same fluid for another result does not. An edit that names the fluid again clears the mark. Bucket lines
     * and item lines keep the rule they always had: an edited pattern does not end their order.
     *
     * @param fluidsByResult the fluid ids the station's complete patterns name after the edit, by what the pattern makes
     */
    public void onProductionPatternsEdited(BlockPos station, Map<Made<ItemKey>, Set<String>> fluidsByResult) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(fluidsByResult, "fluidsByResult");
        if (level == null || level.isClientSide || layout == null)
            return;
        Optional<RackPosition> rack = rackAt(station);
        if (rack.isEmpty())
            return;
        if (ordersWithoutTheirFluid(rack.get(), fluidsByResult).isEmpty())
            fluidPatternMarks.remove(rack.get());
        else
            fluidPatternMarks.putIfAbsent(rack.get(), level.getGameTime());
    }

    /**
     * The open orders at {@code rack} with an unfinished tank line whose fluid no complete pattern with the order's
     * result names in {@code fluidsByResult}.
     */
    private List<UUID> ordersWithoutTheirFluid(RackPosition rack, Map<Made<ItemKey>, Set<String>> fluidsByResult) {
        List<UUID> orphaned = new ArrayList<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.ordersFor(rack)) {
            // Keyed by what the order makes (issue #82, ADR-096), like the patterns: a fluid order and an item order
            // for the fluid's bucket are different results.
            Set<String> fluidsInUse = fluidsByResult.getOrDefault(order.made(), Set.of());
            if (order.isOpen() && order.lines().stream().anyMatch(line -> line.isTank() && !line.isComplete()
                    && line.fluid().filter(fluid -> !fluidsInUse.contains(fluid)).isPresent()))
                orphaned.add(order.id());
        }
        return orphaned;
    }

    /**
     * Server tick, only while a station is marked ({@link #onProductionPatternsEdited}): a mark whose grace has passed is
     * decided against the station's patterns <b>now</b>, and the orders still without their fluid are cancelled. A
     * station that is not loaded any more drops its mark (breaking it cancels its orders anyway).
     */
    private void settleFluidPatternMarks(long now) {
        List<UUID> cancel = new ArrayList<>();
        Iterator<Map.Entry<RackPosition, Long>> marks = fluidPatternMarks.entrySet().iterator();
        while (marks.hasNext()) {
            Map.Entry<RackPosition, Long> mark = marks.next();
            if (now - mark.getValue() < PATTERN_FLUID_GRACE_TICKS)
                continue;
            marks.remove();
            productionStationAt(mark.getKey()).ifPresent(station -> cancel.addAll(
                    ordersWithoutTheirFluid(mark.getKey(), station.fluidsByResult())));
        }
        for (UUID order : cancel)
            cancelProductionOrder(order);
    }

    private void cancelProductionOrdersAt(RackPosition rack) {
        long now = level == null ? 0L : level.getGameTime();
        // The station is gone, so no hold is armed for it (ADR-085): a hold belongs to a station a player can release.
        selectors.withoutHolds(() -> {
            for (ProductionOrder<ItemKey, RackPosition> cancelled : productionOrders.cancelFor(rack, now))
                onProductionOrderEnded(cancelled);
        });
    }

    /**
     * Everything the planner needs to work out a chain, from <b>one</b> snapshot of this aisle (M20, issue #4,
     * ADR-032): the patterns of its production stations, what an ingredient is worth to this caller, the configured
     * bounds, the free order slots, the items the safety stop has stopped, and the room every item's own maximum leaves.
     * <p>
     * Built once per click and never per tick. Nothing in it is read again while the plan is worked out — the budget
     * asks the availability at most once per item, however many times the planner has to try a smaller plan
     * ({@link PlanBudget#fresh()}) — which is what makes a refusal and the plan that follows it talk about the same
     * warehouse.
     *
     * @param ingredients what an ingredient is worth to <b>this</b> caller: the plain {@link #availabilityLookup()} for
     *                    the warehouse's own accounting, and the same lookup behind a rule's reserve for a taker that
     *                    may not spend it ({@link StockAvailability#of}, M15). It bounds both the pattern choice and the
     *                    number of runs at every level, so no step of a chain can be planned against ingredients its
     *                    starter is not allowed to have
     */
    private ProductionPlanInput<ItemKey, RackPosition> productionPlanInput(List<AislePattern> patterns,
            ToLongFunction<ItemKey> ingredients) {
        return productionPlanInput(patterns, ingredients, WareworksConfig.planLimits(), StockAccess.PLAYER);
    }

    /**
     * {@link #productionPlanInput(List, ToLongFunction)} for a taker whose fluid is worth what {@code access} says (issue
     * #55): the fluid a plan may claim is the bays' less the open fluid promises and the fluid keeper's reserve for that
     * access, exactly as the items behind {@code ingredients} are.
     */
    private ProductionPlanInput<ItemKey, RackPosition> productionPlanInput(List<AislePattern> patterns,
            ToLongFunction<ItemKey> ingredients, StockAccess access) {
        return productionPlanInput(patterns, ingredients, WareworksConfig.planLimits(), access);
    }

    /** {@link #productionPlanInput(List, ToLongFunction)} with other bounds than a click's. */
    private ProductionPlanInput<ItemKey, RackPosition> productionPlanInput(List<AislePattern> patterns,
            ToLongFunction<ItemKey> ingredients, PlanLimits limits) {
        return productionPlanInput(patterns, ingredients, limits, StockAccess.PLAYER);
    }

    private ProductionPlanInput<ItemKey, RackPosition> productionPlanInput(List<AislePattern> patterns,
            ToLongFunction<ItemKey> ingredients, PlanLimits limits, StockAccess access) {
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        List<StationPattern<ItemKey, RackPosition>> stationPatterns = new ArrayList<>(patterns.size());
        for (AislePattern candidate : patterns)
            stationPatterns.add(StationPattern.of(candidate.station(), candidate.pattern()));
        int slots = configuredMaxProductionOrders();
        int freeSlots = slots - productionOrders.openCount();
        // productionRoomFor answers Long.MAX_VALUE for an item no rule caps, which is exactly ProductionPlanInput's
        // "as much room as anyone could ask for", so an aisle without stock keepers pays nothing for the question.
        // The keys that may pay a filter cell are measured with the same availability as everything else (ADR-082).
        FluidSupply<ItemKey> fluids = fluidSupplyFor(patterns, access);
        ProductionPlanInput<ItemKey, RackPosition> input = new ProductionPlanInput<>(stationPatterns,
                PlanBudget.of(ingredients), limits, freeSlots, slots, stockPauses::containsKey, this::productionRoomFor,
                ingredientChoices(patterns, ingredients), fluids);
        // The route of each new fluid line and the residue a tank line may use first (issue #70, ADR-093) come from the
        // same supply, so an aisle without a fluid pattern pays nothing for them.
        if (fluids instanceof ControllerFluidSupply supply)
            input = input.withFluidRouting(supply).withStationResidue(supply);
        return input;
    }

    /**
     * The plan input of an automatic restock order through a pattern that uses a fluid (issue #83, D2 and D9): the
     * patterns the row may use and nothing else, paid with {@code budget} (the AUTOMATION availability with every item
     * another row calls for at 0), its filter cells never paid with a called-for item, and the fluid offered as
     * {@code fluids} offers it (the AUTOMATION supply holding back every called-for fluid). The route of each new fluid
     * line and the residue a tank line may use first come from {@code base}, the supply without that hold, exactly as a
     * terminal plan's.
     *
     * @param base           the pass's {@link ControllerFluidSupply} (or {@link FluidSupply#none()} when no pattern of
     *                       the pass uses a fluid)
     * @param fluids         {@code base} with the called-for fluids held back
     * @param calledForItems the items {@code budget} already has at 0, which no filter cell may pay with either
     */
    ProductionPlanInput<ItemKey, RackPosition> restockPlanInput(List<AislePattern> patterns,
            ToLongFunction<ItemKey> budget, PlanLimits limits, FluidSupply<ItemKey> base, FluidSupply<ItemKey> fluids,
            Set<ItemKey> calledForItems) {
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        List<StationPattern<ItemKey, RackPosition>> stationPatterns = new ArrayList<>(patterns.size());
        for (AislePattern candidate : patterns)
            stationPatterns.add(StationPattern.of(candidate.station(), candidate.pattern()));
        int slots = configuredMaxProductionOrders();
        int freeSlots = slots - productionOrders.openCount();
        ProductionPlanInput<ItemKey, RackPosition> input = new ProductionPlanInput<>(stationPatterns,
                PlanBudget.of(budget), limits, freeSlots, slots, stockPauses::containsKey, this::productionRoomFor,
                ingredientChoices(patterns, budget).excluding(calledForItems), fluids);
        if (base instanceof ControllerFluidSupply supply)
            input = input.withFluidRouting(supply).withStationResidue(supply);
        return input;
    }

    /** The supply of an automatic order (issue #83): this aisle's fluid as {@link StockAccess#AUTOMATION} sees it. */
    FluidSupply<ItemKey> automationFluidSupply() {
        return new ControllerFluidSupply(this, StockAccess.AUTOMATION);
    }

    /**
     * How the fluid cells of a pattern at {@code station} reach it (issue #70): the routes and residue of the same
     * {@link ControllerFluidSupply} the planner is given, so a makeable count agrees with what an order is accepted for;
     * by bucket when the aisle has no fluid pattern.
     */
    static ProduciblePlanner.FluidRoutes fluidRoutesAt(FluidSupply<ItemKey> fluids, RackPosition station) {
        return fluids instanceof ControllerFluidSupply supply ? ProduciblePlanner.FluidRoutes.at(station, supply, supply)
                : ProduciblePlanner.FluidRoutes.buckets();
    }

    /**
     * What this aisle can deliver of fluid to a plan over {@code patterns} (issue #55, ADR-089): the controller's
     * {@link ControllerFluidSupply} when any of the patterns has a fluid cell or makes a fluid (issue #82), and
     * {@link FluidSupply#none()} otherwise, so an aisle without fluid patterns pays nothing for the question.
     */
    private FluidSupply<ItemKey> fluidSupplyFor(List<AislePattern> patterns, StockAccess access) {
        for (AislePattern candidate : patterns) {
            if (candidate.pattern().hasFluids() || candidate.pattern().makesFluid())
                return new ControllerFluidSupply(this, access);
        }
        return FluidSupply.none();
    }

    /**
     * Server: what pressing Fetch on a clipboard list would mean against this aisle as it is now
     * ({@code docs/warehouse-system.md} §3.4.4, issue #36, ADR-069) — one row per entry, measured with the click's own
     * planner ({@link ListOrderConfirmation#measure}).
     * <p>
     * The snapshot is the one a click builds ({@link #productionPlanInput(List, ToLongFunction)} over what a player may
     * have of the racks, {@link StockAvailability#of} for {@link StockAccess#PLAYER}) with one difference: the bound on
     * ingredient items is lifted to {@link PlanLimits#MAX_INGREDIENT_ITEMS}. {@code maxPlanIngredientItems} bounds what
     * <b>one click</b> may hand to machines; a list hands its production out portion by portion, and every portion is
     * planned with the real bounds and clamps itself, so applying the bound to a whole entry would call a 212-lantern
     * entry "partly 28" although the order makes all of it. The step bound is per chain shape and is kept, so a chain
     * too long for a click is refused here exactly as the click refuses it.
     * <p>
     * Side-effect free: no order, no request, no promise and no reservation is created. On a client or without an aisle
     * every entry is measured against nothing at all.
     *
     * @param lines   the list order's lines, in list order
     * @param dropped orderable entries the entry cap left on the clipboard
     */
    public ListOrderConfirmation<ItemKey> listConfirmation(List<ListLine<ItemKey>> lines, int dropped) {
        Objects.requireNonNull(lines, "lines");
        if (level == null || level.isClientSide || isRemoved() || layout == null)
            return ListOrderConfirmation.measure(lines, dropped,
                    ProductionPlanInput.<ItemKey, RackPosition>of(List.of(), PlanBudget.of(key -> 0L),
                            WareworksConfig.planLimits(), 0));
        PlanLimits clicks = WareworksConfig.planLimits();
        ProductionPlanInput<ItemKey, RackPosition> base = productionPlanInput(aislePatterns(),
                StockAvailability.of(stockRules(), StockAccess.PLAYER, availabilityLookup()),
                new PlanLimits(clicks.maxSteps(), PlanLimits.MAX_INGREDIENT_ITEMS));
        return ListOrderConfirmation.measure(lines, dropped, base);
    }

    /**
     * The chain that would make {@code amount} items of {@code key} for one click, or the refusal that <b>names the
     * item</b> in the way; empty when nothing is to be produced at all.
     */
    private Optional<ProductionPlanResult<ItemKey, RackPosition>> planProduction(
            ProductionPlanInput<ItemKey, RackPosition> input, ItemKey key, long amount) {
        if (level == null || layout == null || amount < 1L || input.patterns().isEmpty())
            return Optional.empty();
        return Optional.of(ProductionPlanner.plan(input, key, amount));
    }

    /**
     * The chain that would make {@code mb} millibuckets of {@code fluid} for one click (issue #82, ADR-096), or the
     * refusal in the way: the fluid sibling of {@link #planProduction}; empty when nothing is to be produced at all.
     */
    private Optional<ProductionPlanResult<ItemKey, RackPosition>> planFluidProduction(
            ProductionPlanInput<ItemKey, RackPosition> input, FluidKey fluid, long mb) {
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || layout == null || mb < 1L || input.patterns().isEmpty())
            return Optional.empty();
        return Optional.of(ProductionPlanner.planFluid(input, PatternFluids.idOf(fluid.getFluid()), mb));
    }

    /**
     * Server: makes {@code millibuckets} of {@code fluid} at this aisle's own machines (issue #82, ADR-096): the chain is
     * planned from one snapshot for {@code access} ({@link #planFluidProduction}) and started with no request behind it
     * ({@code startProductionPlan(plan, null)}), so the made fluid lands in a bay as stock. The terminal's fluid make
     * offer and the tests call it.
     *
     * @return the millibuckets the chain's root promises, at most {@code millibuckets}; 0 when nothing was started (a
     *         refusal, package mode, no aisle)
     */
    public long makeFluid(FluidKey fluid, long millibuckets, StockAccess access) {
        return makeFluidBacked(fluid, millibuckets, access, null).promisedMb();
    }

    /**
     * What one attempt to make a fluid came to (issue #84, ADR-098).
     *
     * @param promisedMb the millibuckets the started chain's root promises, at most what was asked; 0 when nothing was
     *                   started
     * @param result     the planner's answer, a plan or the refusal in its way; empty when the planner did not run (no
     *                   level or aisle, nothing asked, package mode, no pattern at all)
     */
    public record FluidMakeAttempt(long promisedMb, Optional<ProductionPlanResult<ItemKey, RackPosition>> result) {
        public FluidMakeAttempt {
            Objects.requireNonNull(result, "result");
        }

        static final FluidMakeAttempt NONE = new FluidMakeAttempt(0L, Optional.empty());
    }

    /**
     * {@link #makeFluid}'s body: the chain is planned from one snapshot for {@code access} and started with
     * {@code backing} behind its root ({@code null} for none).
     */
    private FluidMakeAttempt makeFluidBacked(FluidKey fluid, long millibuckets, StockAccess access,
            @Nullable UUID backing) {
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(access, "access");
        if (level == null || level.isClientSide || layout == null || millibuckets < 1L || PackageModeGate.enabled())
            return FluidMakeAttempt.NONE;
        List<AislePattern> patterns = aislePatterns();
        ToLongFunction<ItemKey> ingredients = StockAvailability.of(stockRules(), access, availabilityLookup());
        return startFluidPlan(productionPlanInput(patterns, ingredients, access), fluid, millibuckets, backing);
    }

    private FluidMakeAttempt startFluidPlan(ProductionPlanInput<ItemKey, RackPosition> input, FluidKey fluid,
            long millibuckets, @Nullable UUID backing) {
        Optional<ProductionPlanResult<ItemKey, RackPosition>> result = planFluidProduction(input, fluid, millibuckets);
        ProductionPlan<ItemKey, RackPosition> plan = result.flatMap(ProductionPlanResult::plan).orElse(null);
        if (plan == null)
            return new FluidMakeAttempt(0L, result);
        return new FluidMakeAttempt(Math.min(millibuckets, startProductionPlan(plan, backing)), result);
    }

    /**
     * Server: makes {@code millibuckets} of {@code station}'s demand fluid for it (issue #84, ADR-098 D4): a chain for
     * {@link StockAccess#AUTOMATION} within the aisle's click bounds, its root backed by the station's demand id, so
     * the made fluid counts as being made for that station ({@link ProductionOrders#outstandingFor}). A root backed by
     * a demand id is no request: no request hook acts on it, and {@link #hasOpenProductionPlan} holds no item port back
     * for it. Counted as one planner run of the output evaluation whenever the planner ran.
     */
    public FluidMakeAttempt makeFluidFor(FluidDemandStation station, long millibuckets) {
        Objects.requireNonNull(station, "station");
        Optional<FluidKey> fluid = station.demandFluid();
        if (fluid.isEmpty() || level == null || level.isClientSide || layout == null || millibuckets < 1L
                || PackageModeGate.enabled())
            return FluidMakeAttempt.NONE;
        ToLongFunction<ItemKey> ingredients = StockAvailability.of(stockRules(), StockAccess.AUTOMATION,
                availabilityLookup());
        return makeFluidFor(station, fluid.get(), millibuckets,
                productionPlanInput(aislePatterns(), ingredients, StockAccess.AUTOMATION));
    }

    private FluidMakeAttempt makeFluidFor(FluidDemandStation station, FluidKey fluid, long millibuckets,
            ProductionPlanInput<ItemKey, RackPosition> input) {
        // Never null: a chain without a backing id would hold every item port's chains back (hasOpenProductionPlan).
        UUID backing = Objects.requireNonNull(station.demandId(), "demandId");
        FluidMakeAttempt attempt = startFluidPlan(input, fluid, millibuckets, backing);
        if (attempt.result().isPresent())
            fluidMakePlans++;
        return attempt;
    }

    /**
     * Server: what the lines of a craft fetch at a terminal would meet, and what production chains at this aisle's own
     * machines would make of what the racks cannot give them — measured, and nothing else
     * ({@code docs/warehouse-system.md} §3.4.5, issue #24, slice 3).
     * <p>
     * It is the grid's chain offer, "Oak Planks x8 will be made first": the lines of {@code needs} are walked in its
     * order — the craft order's line order, the grid's first-cell order, the order its portions are requested in — by
     * {@link SequentialPlans}, against <b>one</b> snapshot of this aisle and one shared budget. That budget starts at
     * what a player may have of the racks ({@link StockAvailability#of} for {@code access}, exactly what a portion's
     * request claims and pays its chain with). Each line takes what is left of its item, as its portion's request
     * claims the racks first, and when that is less than it needs, the unchanged ADR-032 planner plans the chain for
     * the rest against what is left then; an accepted chain spends its {@link ProductionPlan#leafDemand()} and the
     * production orders it would open before the next line is walked. So two ingredients made from the same logs are
     * never promised the same logs, a chain is never planned with logs a line fetches as logs, and a line whose items
     * an earlier line's chain uses — a fence gate's planks, after its sticks were made of them — has its own made too,
     * just as its portion will.
     * <p>
     * Every answer is the planner's own and <b>names its item</b>: an accepted chain's promise and its root's whole-run
     * output, or {@link PlanRefusal#PAUSED} about a stopped ingredient, {@link PlanRefusal#NO_PATTERN} about one no
     * production station of the aisle makes (also when the aisle has no production station at all),
     * {@link PlanRefusal#MISSING_INGREDIENT} about the raw material a chain cannot get past ("Oak Log is missing"),
     * {@link PlanRefusal#ORDERS_BUSY} once the earlier chains have taken the free order slots.
     * <p>
     * <b>Side-effect free.</b> No order, no request, no promise and no reservation is created, and nothing is saved:
     * the craft order's portions later go through {@link #request(BlockPos, ItemKey, int, int, StockAccess,
     * RequestAcknowledgement, RequestScope)}, which plans the same chain again from the warehouse as it is then. The
     * preview is a measurement, and the portions are the truth.
     * <p>
     * <b>Cost.</b> One {@link #aislePatterns()} and one availability snapshot per call, and at most one plan per line —
     * nine for a full grid. It is asked only by a terminal's Fetch and the Yes to its question, which are clicks within
     * the menu's per-tick action budget, and never by a stock push (ADR-032, §3.5.6). A measurement that previews
     * several times takes one snapshot for all of them ({@link #productionPreviews}).
     *
     * @param needs  per ingredient, in line order, what its line asks for; amounts of 0 or less are skipped
     * @param access whose availability the lines and chains are measured with: {@link StockAccess#PLAYER} for a
     *               terminal
     * @return per line what it takes out of the racks, and per line the racks cannot serve in full its chain's
     *         preview; nothing on a client or without an aisle
     */
    public FetchPreview<ItemKey> previewProduction(SequencedMap<ItemKey, Long> needs, StockAccess access) {
        return productionPreviews(access).preview(needs);
    }

    /**
     * {@link #previewProduction} for a whole craft fetch measurement, as the {@link CraftFetchQuestion.Chains} it is
     * measured with: every preview it asks for is answered from <b>one</b> snapshot of this aisle — its patterns, the
     * availability, the free order slots — taken at the first preview, so the search for the largest number of crafts
     * whose chains hold compares answers about the same warehouse and resolves the production stations once. A fetch
     * the racks serve takes no snapshot, unless they supply exactly the crafts that fit and fewer fit than were asked
     * for: then one preview one craft past what fits decides whether the room or the stock binds.
     * <p>
     * Use it within the call it was made for, never across ticks: a snapshot does not follow the warehouse.
     *
     * @param access whose availability the chains are planned with: {@link StockAccess#PLAYER} for a terminal
     */
    public CraftFetchQuestion.Chains<ItemKey> productionPreviews(StockAccess access) {
        Objects.requireNonNull(access, "access");
        return new CraftFetchQuestion.Chains<>() {
            /** The aisle as the first preview found it; every later preview of this measurement plans against it. */
            private @Nullable ProductionPlanInput<ItemKey, RackPosition> snapshot;

            @Override
            public FetchPreview<ItemKey> preview(SequencedMap<ItemKey, Long> needs) {
                Objects.requireNonNull(needs, "needs");
                if (needs.isEmpty() || level == null || level.isClientSide || isRemoved() || layout == null)
                    return FetchPreview.none();
                if (snapshot == null)
                    snapshot = productionPlanInput(aislePatterns(),
                            StockAvailability.of(stockRules(), access, availabilityLookup()), access);
                return SequentialPlans.preview(snapshot, needs);
            }
        };
    }

    /**
     * Creates <b>every</b> order of {@code plan} in this tick, children first (M20, issue #4, ADR-032): a chain is
     * accepted all at once or not at all.
     * <p>
     * That atomicity is the whole reservation. The moment the orders exist, every ingredient <i>and</i> every
     * intermediate of the chain is promised by an ordinary supply line — {@link #availableStock} already subtracts what
     * the open orders owe — so the plan itself never has to stay valid, and there is no window in which it is a hope
     * rather than a promise. A half-created chain, on the other hand, would be a parent fetching ingredients for a run
     * nothing is going to complete, which is why {@link ProductionOrders#addAll} is all-or-nothing.
     * <p>
     * Each step names the <b>ingredient line of its parent</b> that its product is for, and the orders are therefore
     * built root first (a child needs its parent's line id) and added children first.
     *
     * @param backingRequest the retrieval request waiting for the ordered item, or {@code null}
     * @return result items the plan's root <b>promises that request</b>, i.e. at most what was asked for (0 when nothing
     * was created). A pattern makes whole runs, so the orders may yield more; that surplus simply lands in stock and was
     * promised to nobody ({@code ProductionOrder#promisedToRequest})
     */
    /**
     * {@code order} bound to its station's Recipe Selector line (ADR-085, design §5.3) when the station selects: it is
     * then gated, credited only out of the station's return input and never by a stock rise. A station in selector
     * mode without a return input still gets the order; it waits for the input and is given it when it is bound.
     *
     * @param runs the runs of the pattern the order was created for (its {@code selectorRuns})
     */
    private ProductionOrder<ItemKey, RackPosition> selectorBound(ProductionOrder<ItemKey, RackPosition> order,
            int runs) {
        Optional<WarehouseProductionBlockEntity> station = productionStationAt(order.station());
        if (station.isEmpty() || !station.get().selectorMode().selects())
            return order;
        if (order.makesFluid()) {
            // A fluid order is bound only at a LOCAL station whose fluid return is a loaded Fluid Intake of this aisle
            // (issue #91, ADR-099): it is credited from there alone. Anywhere else it stays unbound and runs outside
            // the gate as before (ADR-096 P1a); a LOCAL station without a ready fluid return gets no fluid order at all
            // (R4, checked before an order is planned).
            if (station.get().selectorMode() != SelectorMode.LOCAL)
                return order;
            return readyFluidReturn(station.get()).map(rack -> order.withSelector(rack, runs)).orElse(order);
        }
        RackPosition returnInput = station.get().selectorReturnInput().flatMap(this::rackAt)
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.INPUT).orElse(null);
        return order.withSelector(returnInput, runs);
    }

    /**
     * The rack position of {@code station}'s fluid return when it is ready (issue #91, ADR-099): bound, loaded and a
     * {@link LocationKind#FLUID_INPUT} member of this aisle. Empty otherwise.
     */
    private Optional<RackPosition> readyFluidReturn(WarehouseProductionBlockEntity station) {
        return station.selectorFluidReturn().filter(pos -> level != null && level.isLoaded(pos)).flatMap(this::rackAt)
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.FLUID_INPUT);
    }

    /**
     * Whether {@code station}'s fluid return is ready (issue #91, ADR-099): bound, loaded and a Fluid Intake member of
     * this aisle, the same rule the planner and the order binding use. The station's goggles and pattern screen ask it,
     * so they never call a return ready that the controller would not use. Reads the membership map, no world search.
     */
    public boolean selectorFluidReturnReady(WarehouseProductionBlockEntity station) {
        return level != null && !level.isClientSide && readyFluidReturn(station).isPresent();
    }

    /**
     * Whether {@code station} is a LOCAL Recipe Selector station without a ready fluid return (issue #91, R4): its
     * patterns that make a fluid are then left out of everything the planner sees, so no fluid order is created there.
     */
    private boolean lacksFluidReturn(WarehouseProductionBlockEntity station) {
        return station.selectorMode() == SelectorMode.LOCAL && readyFluidReturn(station).isEmpty();
    }

    /**
     * The fluids a pattern of a loaded LOCAL Recipe Selector station makes while that station has no ready fluid return
     * (issue #91, R4), less every fluid another pattern of the aisle can still make ({@link #producibleFluids()}). The
     * terminal keeps a cell for them and the terminal, a keeper's fluid row and a Fluid Output name the reason
     * ({@code NO_FLUID_RETURN}) instead of "no pattern". One pass over the production stations, asked only when a
     * fluid would otherwise read as not made; empty in package mode, where nothing is made anyway.
     */
    public Set<FluidKey> fluidsWithoutReturn() {
        if (level == null || level.isClientSide || layout == null || PackageModeGate.enabled())
            return Set.of();
        Set<FluidKey> fluids = new LinkedHashSet<>();
        for (LocationRecord record : membership.records(LocationKind.PRODUCTION)) {
            BlockPos pos = layout.rackPos(record.position());
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station)
                    || station.isRemoved() || !lacksFluidReturn(station))
                continue;
            for (WarehouseProductionBlockEntity.SlotPattern slot : station.activeSlots()) {
                slot.pattern().fluidResult().filter(cell -> !fluidPauses.containsKey(cell.fluid()))
                        .flatMap(cell -> PatternFluids.resolve(cell.fluid()))
                        .ifPresent(fluid -> fluids.add(FluidKey.of(fluid)));
            }
        }
        if (!fluids.isEmpty())
            fluids.removeAll(producibleFluids());
        return fluids;
    }

    private int startProductionPlan(ProductionPlan<ItemKey, RackPosition> plan, @Nullable UUID backingRequest) {
        return startPlan(plan, backingRequest, false);
    }

    /**
     * Starts a plan whose root is an automatic restock order (issue #83, D2): the same orders as
     * {@link #startProductionPlan}, with the root built by {@code ProductionOrder#restock}, so it has no request behind it
     * and counts as one of the aisle's restock orders.
     *
     * @return whether the plan's orders were really added (package mode, a missing level and a full queue start nothing)
     */
    boolean startRestockPlan(ProductionPlan<ItemKey, RackPosition> plan) {
        return startPlan(plan, null, true) > 0;
    }

    private int startPlan(ProductionPlan<ItemKey, RackPosition> plan, @Nullable UUID backingRequest,
            boolean restock) {
        // Package mode's hard backstop (issue #40, R-PR-1): no production order is created, whoever asks. The patterns
        // already answer empty, so this is only reached by a plan made from somewhere else.
        if (level == null || layout == null || PackageModeGate.enabled())
            return 0;
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        long now = level.getGameTime();
        long timeout = productionTimeoutTicks();
        int promised = (int) Math.min(Integer.MAX_VALUE, plan.rootPromise());
        Map<Integer, ProductionOrder<ItemKey, RackPosition>> byNode = new HashMap<>();
        // Fluid already standing in a station's compartment, credited to the plan's tank lines once (issue #70).
        Map<RackPosition, Map<FluidKey, Long>> residueCredited = new HashMap<>();
        // Root first, because a step can only name a line of an order that already exists.
        for (int index = plan.steps() - 1; index >= 0; index--) {
            PlanNode<ItemKey, RackPosition> node = plan.node(index);
            ProductionOrder<ItemKey, RackPosition> order;
            // Every order is built from the node's concrete lines (ADR-082): a filter cell became the keys the plan chose,
            // and the order never refers back to its pattern.
            if (node.isRoot() && restock) {
                order = ProductionOrder.restock(UUID.randomUUID(), node.station(), node.pattern(), node.runs(),
                        node.lines(), UUID::randomUUID, now, timeout);
            } else if (node.isRoot()) {
                // A fluid root (issue #82) keeps no stock baseline: it is completed by collected fluid only.
                long resultStock = plan.made().itemKey().map(stock::count).orElse(0L);
                order = ProductionOrder.start(UUID.randomUUID(), node.station(), node.pattern(), node.runs(),
                        node.lines(), UUID::randomUUID, now, timeout, resultStock, backingRequest, promised);
            } else {
                ProductionOrder<ItemKey, RackPosition> parent = byNode.get(node.parent());
                Optional<UUID> line = parent == null || node.parentLine() < 0
                        || node.parentLine() >= parent.lines().size() ? Optional.empty()
                        : Optional.of(parent.lines().get(node.parentLine()).id());
                if (line.isEmpty()) {
                    // Unreachable: a node names a line of its parent by construction (ProductionPlan checks it).
                    // Creating nothing is the only safe answer, because a step without a parent line is not a step.
                    Wareworks.LOGGER.warn("Production plan for {} at {} dropped: step {} has no line to feed",
                            plan.made(), worldPosition, index);
                    return 0;
                }
                order = ProductionOrder.step(UUID.randomUUID(), node.station(), node.pattern(), node.runs(),
                        node.lines(), UUID::randomUUID, now, timeout, line.get());
            }
            order = withTankResidue(order, residueCredited.computeIfAbsent(node.station(), rack -> new HashMap<>()),
                    now, timeout);
            byNode.put(index, selectorBound(order, node.runs()));
        }
        List<ProductionOrder<ItemKey, RackPosition>> batch = new ArrayList<>(plan.steps());
        for (int index = 0; index < plan.steps(); index++)
            batch.add(byNode.get(index));
        if (!productionOrders.addAll(batch))
            return 0;
        selectors.invalidate();
        setChanged();
        markChunkKeepDirty(); // M19: an open order is work, and every step of a plan is one of these
        return promised;
    }

    /** GameTests only (issue #55): puts a production order made by hand into this aisle; whether it was accepted. */
    public boolean addProductionOrderForTest(ProductionOrder<ItemKey, RackPosition> order) {
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        boolean added = productionOrders.add(order);
        if (added) {
            selectors.invalidate();
            setChanged();
        }
        return added;
    }

    /**
     * GameTests only (issue #77): this controller treats the fluid output at {@code rack} as one whose chunk is not loaded
     * ({@code unloaded}) or as loaded again. A GameTest cannot unload its own area (vanilla force-loads it), and a block
     * entity taken out of the level is made again by the next lookup, so this is the one way to see what an unloaded
     * output leaves in the ledgers. Unsaved.
     */
    public void setFluidOutputUnloadedForTest(RackPosition rack, boolean unloaded) {
        Objects.requireNonNull(rack, "rack");
        if (unloaded)
            fluidOutputsUnloadedForTest.add(rack);
        else
            fluidOutputsUnloadedForTest.remove(rack);
    }

    /** GameTests only (issue #55): the fluid supply a click of a player plans with. */
    public FluidSupply<ItemKey> fluidSupplyForTest() {
        return new ControllerFluidSupply(this, StockAccess.PLAYER);
    }

    /**
     * GameTests only (issue #82): the route a new fluid line of {@code fluidId} to production station {@code station}
     * would take if a plan were made now ({@link ControllerFluidSupply#route}).
     */
    public FluidRoute fluidRouteForTest(String fluidId, RackPosition station) {
        return new ControllerFluidSupply(this, StockAccess.PLAYER).route(fluidId, station);
    }

    /**
     * Whether a <b>chain</b> started for the output station at {@code destination} is still running (M20, decision 3):
     * the "at most one open request at a time" rule of a continuous requesting port (M17), extended to plans.
     * <p>
     * A redstone port may start a whole chain, and that is unattended: a clock pulsing a port that can spend ingredients
     * into a tree of machines is exactly the overnight drain ADR-027 forbids. A plan is attributed to the port through
     * its root's backing request, which is open for as long as the chain is: the request only closes once the produced
     * items have been delivered there.
     * <p>
     * <b>A plan is open while any of its orders is</b>, and that is the whole point of asking it this way round (M20
     * review fix). The steps of a chain are the <b>first</b> orders to finish; the root then still has to fetch the
     * intermediate, wait for its own machine and have the product delivered, which is usually the longest part. Asking
     * "is an open order a step" therefore answered "no plan here" for most of a chain's life, and a clock could stack a
     * second, third and fourth chain into the same machines. The finished steps are still in the collection while their
     * plan runs ({@link ProductionOrders#prune} ages a plan out as a whole), so counting the plan's members is exact.
     * <p>
     * <b>A chain nobody is waiting for holds every port back.</b> A plan whose root has lost its backing request — the
     * request was cancelled, pruned with its output or reduced to nothing ({@link ProductionOrders#detachRequest}) —
     * cannot be attributed to a destination any more, and answering "not this port's" for it would let the very pulse
     * that this guard exists for start a second chain. It keeps running, so it is treated as one open plan for every
     * port; it is bounded in time, and the answer a port is given is "the warehouse is busy", which is true.
     * <p>
     * Costs one walk of the open orders, each with a bounded walk of its own plan, and only for a
     * {@link StockAccess#AUTOMATION} request that really would create a chain.
     */
    public boolean hasOpenProductionPlan(BlockPos destination) {
        Objects.requireNonNull(destination, "destination");
        Set<UUID> seen = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            ProductionOrder<ItemKey, RackPosition> root = productionOrders.rootOf(order.id()).orElse(order);
            if (!seen.add(root.id()))
                continue; // one answer per plan, however many of its orders are open
            if (productionOrders.planOf(root.id()).size() <= 1)
                continue; // a single order is nobody's plan
            Optional<UUID> request = root.backingRequest();
            if (request.isEmpty())
                return true;
            if (requests.get(request.get()).filter(waiting -> waiting.destination().equals(destination)).isPresent())
                return true;
        }
        return false;
    }

    /** The whole plan production order {@code id} belongs to, in dependency order; an order in no plan is one of one. */
    public List<ProductionOrder<ItemKey, RackPosition>> productionPlanOf(UUID id) {
        return id == null ? List.of() : productionOrders.planOf(id);
    }

    /** Open production orders of this aisle that are a <b>step</b> of a chain, i.e. that another order waits for. */
    public int openProductionStepCount() {
        return productionOrders.openStepCount();
    }

    /**
     * The screen rows for {@code orders} (M20, issue #4, ADR-032): every order with the plan it belongs to, how deep in
     * that plan it sits, the <b>address</b> of the station it runs at and whether it is waiting for an earlier step.
     * <p>
     * It lives here, in the one place that owns the orders, because both screens show these rows — the terminal's
     * production section and a production station's own list — and a plan that looked different in the two would be
     * worse than no plan display at all. The terminal in particular has no aisle layout and no aisle letter, so only the
     * server can name an address ({@code docs/warehouse-system.md} §3.4.2).
     * <p>
     * <b>A plan of one order is no plan.</b> An ordinary single-level order gets an empty plan id, depth 0 and
     * {@code waitingForStep = false}, which is exactly the row it had before M20: a warehouse that runs no chains looks
     * unchanged, on the wire and on the screen.
     * <p>
     * Cost: one {@link ProductionOrders#planOf} walk per plan, memoised over the rows of one push, plus one
     * {@code hasOpenChildren} lookup per open order. Nothing here reads an inventory or the world.
     */
    public List<ProductionScreenState.OrderView> productionOrderViews(
            List<ProductionOrder<ItemKey, RackPosition>> orders) {
        Objects.requireNonNull(orders, "orders");
        if (orders.isEmpty())
            return List.of();
        Map<UUID, Optional<UUID>> planOfOrder = new HashMap<>();
        Map<UUID, Integer> planSizes = new HashMap<>();
        List<ProductionScreenState.OrderView> views = new ArrayList<>(orders.size());
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            Optional<UUID> plan = planOfOrder.computeIfAbsent(order.id(), id -> {
                UUID root = productionOrders.rootOf(id).map(ProductionOrder::id).orElse(id);
                int size = planSizes.computeIfAbsent(root, member -> productionOrders.planOf(member).size());
                return size > 1 ? Optional.of(root) : Optional.empty();
            });
            int depth = plan.isPresent() ? productionOrders.depthOf(order.id()) : 0;
            boolean waiting = waitsForStep(order);
            // What a filter cell chose for this order (ADR-082): the concrete lines, which never change once created.
            List<ProductionScreenState.EntryView> uses = new ArrayList<>(ProductionScreenState.MAX_USES_SHOWN);
            int usesMore = 0;
            for (SupplyLine<ItemKey> line : order.lines()) {
                if (line.choice().isEmpty())
                    continue;
                if (uses.size() < ProductionScreenState.MAX_USES_SHOWN)
                    uses.add(new ProductionScreenState.EntryView(uses.size(), line.key(), line.required()));
                else
                    usesMore++;
            }
            // Why it waits at its Recipe Selector station (ADR-085), and the item the wait text names.
            SelectorWait selectorWait = waiting ? SelectorWait.NONE : waitsForSelector(order);
            // A fluid order (issue #82) carries its fluid; its fluid's bucket only names it where a key is needed.
            ItemKey shown = order.itemResult().or(() -> order.resultFluid().flatMap(FluidResults::bucketOf))
                    .orElseGet(() -> ItemKey.of(Items.BUCKET));
            views.add(new ProductionScreenState.OrderView(order.id(), order.state(), shown,
                    order.resultAmount(), order.produced(), order.outstandingIngredients(),
                    order.ingredientsAtMachine(), plan, depth, stationAddress(order.station()), waiting, uses,
                    usesMore, selectorWait, selectorWaitItem(order, selectorWait), order.resultFluid(),
                    selectorWaitFluid(order, selectorWait)));
        }
        return List.copyOf(views);
    }

    /**
     * What the filter cells of {@code station}'s patterns would take right now (ADR-082, {@code warehouse-system.md}
     * §3.5.8): one view per filter of a slot, in slot order, at most {@link ProductionScreenState#MAX_CHOICE_VIEWS}.
     * <p>
     * The matches are this aisle's stock keys the filter allows, without the slot's result, narrowed to what the Crafter
     * takes while a Crafter Feeder is attached and the slot's check passed, and ranked exactly as a player's order would
     * pick them ({@link ChoiceAllocator#ranked}: plain items first, then the most free stock, then the most a player may
     * have). The number shown with each is what a player may have of it, as the terminal shows it.
     * <p>
     * Cost: only while a station screen is open, at its push interval. The stock matches of a filter come from the
     * {@link FilterMatchCache}, which rebuilds them only when a key came or went; no inventory is read.
     */
    public List<ProductionScreenState.ChoiceView> choiceViews(WarehouseProductionBlockEntity station) {
        Objects.requireNonNull(station, "station");
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        ProductionPatterns patterns = station.patterns();
        List<ProductionScreenState.ChoiceView> views = new ArrayList<>();
        AisleChoices choices = null;
        ToLongFunction<ItemKey> player = null;
        ChoiceAllocator.FreeMemo<ItemKey> free = null;
        PlanBudget<ItemKey> budget = null;
        boolean feeder = station.attachedFeeder().isPresent();
        for (int slot = 0; slot < patterns.size(); slot++) {
            for (Map.Entry<ItemKey, Integer> group : patterns.filterGroups(slot).entrySet()) {
                if (views.size() >= ProductionScreenState.MAX_CHOICE_VIEWS)
                    return List.copyOf(views);
                if (choices == null) {
                    ToLongFunction<ItemKey> lookup = availabilityLookup();
                    player = StockAvailability.of(stockRules(), StockAccess.PLAYER, lookup);
                    choices = new AisleChoices(level, filterMatches, stock.readOnlyView(),
                            dispatch.relocationsByKey().keySet(), List.of(), player,
                            StockAvailability.of(stockRules(), StockAccess.AUTOMATION, lookup),
                            this::productionStationAt);
                    free = new ChoiceAllocator.FreeMemo<>(choices);
                    budget = PlanBudget.of(player);
                }
                ItemKey filter = group.getKey();
                int perRun = group.getValue();
                int pattern = slot;
                List<ItemKey> stocked = new ArrayList<>(choices.stockMatches(filter,
                        patterns.keyAt(slot, ProductionPatterns.RESULT_ENTRY)));
                if (feeder && station.crafterCheck(slot).check() == CrafterPatternCheck.VALID)
                    stocked.removeIf(key -> !station.crafterTakes(pattern, filter, key));
                stocked.sort(ItemKey.ORDER);
                List<ItemKey> ranked = ChoiceAllocator.ranked(stocked, budget, choices, key -> false, free);
                List<ProductionScreenState.MatchView> matches = new ArrayList<>();
                boolean oneRun = false;
                for (ItemKey key : ranked) {
                    long available = player.applyAsLong(key);
                    oneRun |= available >= perRun;
                    if (matches.size() < ProductionScreenState.MAX_MATCHES_SHOWN)
                        matches.add(new ProductionScreenState.MatchView(key, available));
                }
                Optional<ItemKey> representative = ranked.isEmpty()
                        ? PatternFilterCells.examples(filter, level).stream().findFirst()
                        : Optional.of(ranked.getFirst());
                views.add(new ProductionScreenState.ChoiceView(slot, filter, representative, matches,
                        ranked.size() - matches.size(), !ranked.isEmpty() && !oneRun,
                        PatternFilterCells.denies(filter), feeder, perRun));
            }
        }
        return List.copyOf(views);
    }

    /**
     * Whether {@code order} is an open order of a plan that is <b>fetching nothing</b> because an earlier step of its
     * own chain is still running (M20, issue #4, ADR-032).
     * <p>
     * The one definition of that state: {@link #productionOrderViews} sends it to both screens, a production station's
     * goggle line asks it about its oldest order, and {@link #supplyNeeds} acts on the same question by handing such an
     * order nothing. A surface that worked it out for itself could contradict what the aisle really does.
     */
    public boolean waitsForStep(ProductionOrder<ItemKey, RackPosition> order) {
        return order != null && order.isOpen() && productionOrders.hasOpenChildren(order.id());
    }

    // --- Recipe Selector stations (ADR-085) --------------------------------------------------------------------------

    /**
     * Why {@code order} fetches nothing (or only one run) at its Recipe Selector station right now (ADR-085, design
     * §5.3): the one definition behind the screens, the terminal and the goggles, next to {@link #waitsForStep}.
     * {@link SelectorWait#NONE} for an order at a station without a selector, and for an admitted one.
     */
    public SelectorWait waitsForSelector(ProductionOrder<ItemKey, RackPosition> order) {
        if (level == null || level.isClientSide || order == null)
            return SelectorWait.NONE;
        return selectors.waitOf(order);
    }

    /**
     * Server: the open orders whose deadline the Recipe Selector stations hold back in this tick (ADR-085, design §9):
     * queued and held ones, and those of a station that is not loaded. Read-only; the visual scenarios watch with it
     * that a queued order's deadline starts over when it leaves the queue.
     */
    public Set<UUID> selectorPausedOrders() {
        if (level == null || level.isClientSide || !selectors.any())
            return Set.of();
        return Set.copyOf(selectors.paused());
    }

    /**
     * The item the wait text of {@code order} names (ADR-085, design §12): the result that goes first for a queue
     * ({@code BEHIND}, {@code LINE_BUSY}, {@code PROBE_BEHIND}), the item that came back unexpectedly for a hold of that
     * cause; empty for every other wait, and for a hold whose ingredients were lost in the line.
     */
    public Optional<ItemKey> selectorWaitItem(ProductionOrder<ItemKey, RackPosition> order, SelectorWait wait) {
        if (level == null || level.isClientSide || order == null || wait == null)
            return Optional.empty();
        SelectorStations.View view = switch (wait) {
            case BEHIND, LINE_BUSY, PROBE_BEHIND, HOLD -> selectors.views().get(order.station());
            default -> null;
        };
        if (view == null)
            return Optional.empty();
        if (wait == SelectorWait.HOLD)
            return view.station() == null ? Optional.empty()
                    : view.station().selectorHold().flatMap(SelectorHold::unexpected);
        return view.decision() == null ? Optional.empty() : view.decision().firstResult();
    }

    /**
     * The fluid the wait text of {@code order} names instead of {@link #selectorWaitItem} (issue #91, R8): for a queue
     * behind a fluid line, that line's fluid (the station's {@code selectionFluid} when the first result is the line it
     * is set to, else the fluid of the open bound fluid order whose bucket goes first); empty for every other wait and
     * for an item line.
     */
    public Optional<String> selectorWaitFluid(ProductionOrder<ItemKey, RackPosition> order, SelectorWait wait) {
        if (level == null || level.isClientSide || order == null || wait == null)
            return Optional.empty();
        if (wait != SelectorWait.BEHIND && wait != SelectorWait.LINE_BUSY && wait != SelectorWait.PROBE_BEHIND)
            return Optional.empty();
        SelectorStations.View view = selectors.views().get(order.station());
        if (view == null || view.decision() == null)
            return Optional.empty();
        Optional<ItemKey> first = view.decision().firstResult();
        if (first.isEmpty())
            return Optional.empty();
        if (view.station() != null && view.station().selectionFluid().isPresent()
                && view.station().selection().equals(first))
            return view.station().selectionFluid();
        for (ProductionOrder<ItemKey, RackPosition> other : productionOrders.ordersFor(order.station())) {
            if (other.isOpen() && other.selectorBound() && other.makesFluid()
                    && SelectorStations.LINE_KEY.keyOf(other).equals(first))
                return other.resultFluid();
        }
        return Optional.empty();
    }

    /**
     * Server: what the selector gate decides for the station at {@code station} in this tick, if it is a loaded
     * Recipe Selector station of this aisle (GameTests and screens).
     */
    public Optional<SelectorGate.Decision<ItemKey>> selectorDecision(BlockPos station) {
        Objects.requireNonNull(station, "station");
        if (level == null || level.isClientSide)
            return Optional.empty();
        return rackAt(station).map(rack -> selectors.views().get(rack)).map(SelectorStations.View::decision);
    }

    /**
     * Server: the fault the selector gate was given for the station at {@code station} in this tick (no selector, no
     * return input, a filter item, ...), the one the station's screen and goggles name (ADR-085, design §12); empty for
     * a station that has none, is not loaded or does not select.
     */
    public Optional<SelectorWait> selectorFault(BlockPos station) {
        Objects.requireNonNull(station, "station");
        if (level == null || level.isClientSide)
            return Optional.empty();
        return rackAt(station).map(rack -> selectors.views().get(rack)).flatMap(SelectorStations.View::fault);
    }

    /**
     * Quarantine for the planner ({@code PlannerInput#storeHeld}, ADR-085 I7): whether the items of {@code key} must
     * stay in the input at {@code input} because it is a selector station's return input and the station does not
     * expect them. Free for an aisle without a selector station.
     */
    public boolean selectorStoreHeld(RackPosition input, ItemKey key) {
        if (level == null || level.isClientSide)
            return false;
        return selectors.storeHeld(input, key);
    }

    /** Whether the input at {@code input} is the return input of a Recipe Selector station of this aisle. */
    boolean isSelectorReturnInput(RackPosition input) {
        return level != null && !level.isClientSide && selectors.stationReturningAt(input).isPresent();
    }

    /**
     * The planner's hold on an input's items ({@code PlannerInput#storeHeld}): the Recipe Selector's quarantine
     * ({@link #selectorStoreHeld}, ADR-085) or package mode's backstop ({@link #packageModeHolds}). With package mode
     * off this is exactly {@link #selectorStoreHeld}.
     */
    public boolean storeHeld(RackPosition input, ItemKey key) {
        return selectorStoreHeld(input, key) || packageModeHolds(key);
    }

    /**
     * Package mode's backstop (issue #40, design R-IN-6): whether loose items of {@code key} must stay in whichever
     * input holds them instead of being stored. True for every loose key that no drain allowance covers
     * ({@link #packageModeDrainAllowance}); never for a package, and never with package mode off. Whatever slipped
     * past an entrance's gate, was in a buffer when the world loaded with the mode on, or was rerouted into an input as
     * a crane's leftover therefore waits there, visible in the goggles, until a player takes it out with an empty hand
     * ({@code WarehouseInputBlockEntity#takeQuarantined}). It is never stored and never lost.
     */
    public boolean packageModeHolds(ItemKey key) {
        if (!PackageModeGate.enabled() || PackageModeGate.isPackage(key) || level == null || level.isClientSide)
            return false;
        // One pass over the orders and no copy of them: the planner asks this for every key of every input it plans.
        return packageDrainRemaining(key) <= 0L;
    }

    /**
     * What the drain rule still lets in and stores of the loose key {@code key} ({@link PackageModeDrain#remaining}):
     * the results the open and ended orders' machines can still give back, their empty containers and the rests of
     * forgotten orders, minus everything already let through. Only asked with package mode on.
     */
    private long packageDrainRemaining(ItemKey key) {
        return packageDrain.remaining(productionOrders.view(), key, this::emptyContainerOf);
    }

    /**
     * The empty container the crane fills to deliver the fluid {@code fluidId} to a production station (ADR-089), as
     * {@link ControllerFluidSupply} delivers it, whatever the bays hold right now; empty for a fluid that cannot be
     * delivered.
     */
    Optional<ItemKey> emptyContainerOfFluid(String fluidId) {
        Optional<Fluid> fluid = PatternFluids.resolve(fluidId);
        if (fluid.isEmpty() || fluid.get().getBucket() == Items.AIR)
            return Optional.empty();
        FluidKey fluidKey = FluidKey.of(fluid.get());
        return fillRecipe(ItemKey.of(fluid.get().getBucket())).filter(recipe -> recipe.fluid().equals(fluidKey))
                .map(FillLedger.Recipe::emptyKey);
    }

    /** The empty form of the filled container {@code key} (a water bucket's bucket), read once per key. */
    Optional<ItemKey> emptyContainerOf(ItemKey key) {
        Optional<ItemKey> known = packageContainerReturns.get(key);
        if (known != null)
            return known;
        Optional<ItemKey> empty = FluidContainers.carriesFluid(key)
                ? FluidContainers.drained(key).map(FluidContainers.Drained::emptied)
                : Optional.empty();
        packageContainerReturns.put(key, empty);
        return empty;
    }

    /**
     * Package mode's cap on storing a loose key (review fix, 2026-11-22): what the drain rule still lets through, minus
     * what a transport job is already carrying in. {@link Long#MAX_VALUE} with package mode off, on a client and for a
     * package. The planner keeps whatever is over it in its input, where it waits for the drain or a hand.
     */
    private long looseDrainHeadroom(ItemKey key) {
        if (!PackageModeGate.enabled() || level == null || level.isClientSide || PackageModeGate.isPackage(key))
            return Long.MAX_VALUE;
        return Math.max(0L, packageDrainRemaining(key) - inbound(key));
    }

    /**
     * Package mode's drain rule ({@link PackageModeDrain}, owner decision E2): the loose results the production orders
     * of this aisle still let in, per result key. Empty with package mode off or on a client. Read live: an input
     * keeps its own copy for a few ticks, so a refused funnel asking every tick does not land here.
     */
    public Map<ItemKey, Long> packageModeDrainAllowance() {
        if (!PackageModeGate.enabled() || level == null || level.isClientSide)
            return Map.of();
        return Map.copyOf(packageDrain.allowance(productionOrders.view(), this::emptyContainerOf));
    }

    /**
     * Server: whether the quarantine keeps the items of {@code key} in the Warehouse Input at the world position
     * {@code input} ({@link #selectorStoreHeld}), so a player may take them out of it by hand (ADR-085 I7, design §8:
     * the hold asks the player to). False for any other input or key.
     */
    public boolean selectorQuarantines(BlockPos input, ItemKey key) {
        if (level == null || level.isClientSide)
            return false;
        return rackAt(input).map(rack -> selectors.storeHeld(rack, key)).orElse(false);
    }

    /**
     * GameTests only: arms {@code hold} for the station at {@code station} the way an order that ends while its station
     * is not loaded does (ADR-085, I5): it waits in the controller, saved with it, until the station is next seen.
     */
    public void pendSelectorHoldForTest(BlockPos station, SelectorHold hold) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(hold, "hold");
        rackAt(station).ifPresent(rack -> selectors.pendHoldForTest(rack, hold));
    }

    /**
     * GameTests only: the selector side treats the station at {@code station} as not loaded while {@code hidden}
     * (ADR-085, I4, I7), so its fail-closed paths can be tested in a structure whose chunks never unload.
     */
    public void hideSelectorStationForTest(BlockPos station, boolean hidden) {
        Objects.requireNonNull(station, "station");
        rackAt(station).ifPresent(rack -> selectors.hideStationForTest(rack, hidden));
    }

    /** Server: a production station changed its selector mode, link, return input or hold, or loaded (ADR-085). */
    public void onSelectorStationChanged(BlockPos station) {
        Objects.requireNonNull(station, "station");
        selectors.markStale();
    }

    /**
     * Server: the station at {@code station} switched its Recipe Selector off (ADR-085, design §3.3). It accepts that
     * only while none of its orders is engaged, so its open orders simply become ordinary orders again.
     */
    public void onSelectorSwitchedOff(BlockPos station) {
        Objects.requireNonNull(station, "station");
        rackAt(station).ifPresent(rack -> {
            if (!productionOrders.unbindSelector(rack).isEmpty())
                setChanged();
        });
        selectors.markStale();
    }

    /** Server: whether an open order of the station at {@code station} has handed ingredients over (ADR-085). */
    public boolean selectorStationEngaged(BlockPos station) {
        Objects.requireNonNull(station, "station");
        return rackAt(station).map(selectors::engaged).orElse(false);
    }

    /** What binding a return input to a selector station came to (ADR-085, design §3.5). */
    public enum ReturnInputBinding {
        /** Bound; the station's open orders that handed nothing over now return through it. */
        BOUND,
        /** The station is no production station of this aisle. */
        REFUSED_NOT_HERE,
        /** The block is no Warehouse Input of this aisle. */
        REFUSED_NOT_AN_INPUT,
        /** The input belongs to another warehouse. */
        REFUSED_OTHER_CONTROLLER,
        /** The input is already the return input of another selector station. */
        REFUSED_INPUT_TAKEN,
        /** An order of the station has ingredients in its line: its products may be on their way back already. */
        REFUSED_ENGAGED,
        /** The block is no Fluid Intake of this aisle (a fluid return, issue #91, ADR-099). */
        REFUSED_NOT_AN_INTAKE,
        /**
         * The station runs recipe slips (an Ender Recipe Selector): its far factory sends no fluid back, so it gets no
         * fluid return (issue #91, spec D2 and R7).
         */
        REFUSED_SLIPS
    }

    /**
     * Server: binds the Warehouse Input at {@code input} as the return input of {@code station} (ADR-085, design §3.5).
     * Only that input completes the station's selector orders, and while the station selects it stores only what the
     * station makes. A rebinding replaces the old input.
     */
    public ReturnInputBinding bindSelectorReturnInput(WarehouseProductionBlockEntity station, BlockPos input) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(input, "input");
        if (level == null || level.isClientSide || layout == null)
            return ReturnInputBinding.REFUSED_NOT_HERE;
        Optional<RackPosition> stationRack = rackAt(station.getBlockPos())
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.PRODUCTION);
        if (stationRack.isEmpty())
            return ReturnInputBinding.REFUSED_NOT_HERE;
        Optional<RackPosition> inputRack = rackAt(input)
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.INPUT);
        if (inputRack.isEmpty()) {
            Optional<WarehouseControllerBlockEntity> owner = WarehouseRegistry.findController(level, input);
            return owner.isPresent() && owner.get() != this ? ReturnInputBinding.REFUSED_OTHER_CONTROLLER
                    : ReturnInputBinding.REFUSED_NOT_AN_INPUT;
        }
        // Another station of this aisle that returns through the same input: the loaded ones say so themselves, an
        // unloaded one through what was last seen of it and the orders it still has open.
        if (selectors.returnInputTaken(stationRack.get(), input, inputRack.get()))
            return ReturnInputBinding.REFUSED_INPUT_TAKEN;
        // Only item orders come back through it (issue #91, R10): a fluid order in the line does not stop this binding.
        if (selectors.itemEngaged(stationRack.get()))
            return ReturnInputBinding.REFUSED_ENGAGED;
        station.setSelectorReturnInput(Optional.of(input));
        productionOrders.bindSelectorReturn(stationRack.get(), inputRack.get());
        selectors.markStale();
        setChanged();
        return ReturnInputBinding.BOUND;
    }

    /**
     * Server: binds the Fluid Intake at {@code intake} as the fluid return of {@code station} (issue #91, ADR-099): the
     * station's fluid orders are credited only from there. Refused, in this order: the station is no production station
     * of this aisle; the station runs recipe slips (Ender tier, spec D2); the block is no Fluid Intake of this aisle
     * (or of another warehouse); the intake already returns for another station; a fluid order of the station is in
     * the line. An item order in the line never refuses it (R10). A rebinding replaces the old intake. Reads one block entity and the membership map, no world search.
     */
    public ReturnInputBinding bindSelectorFluidReturn(WarehouseProductionBlockEntity station, BlockPos intake) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(intake, "intake");
        if (level == null || level.isClientSide || layout == null)
            return ReturnInputBinding.REFUSED_NOT_HERE;
        Optional<RackPosition> stationRack = rackAt(station.getBlockPos())
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.PRODUCTION);
        if (stationRack.isEmpty())
            return ReturnInputBinding.REFUSED_NOT_HERE;
        // A station without a selector yet may bind one (like its item return input) before the selector is placed.
        if (station.selectorMode() == SelectorMode.SLIPS)
            return ReturnInputBinding.REFUSED_SLIPS;
        Optional<RackPosition> intakeRack = rackAt(intake)
                .filter(rack -> membership.kindAt(rack).orElse(null) == LocationKind.FLUID_INPUT);
        if (intakeRack.isEmpty()) {
            Optional<WarehouseControllerBlockEntity> owner = WarehouseRegistry.findController(level, intake);
            return owner.isPresent() && owner.get() != this ? ReturnInputBinding.REFUSED_OTHER_CONTROLLER
                    : ReturnInputBinding.REFUSED_NOT_AN_INTAKE;
        }
        if (selectors.fluidReturnTaken(stationRack.get(), intake, intakeRack.get()))
            return ReturnInputBinding.REFUSED_INPUT_TAKEN;
        if (selectors.fluidEngaged(stationRack.get()))
            return ReturnInputBinding.REFUSED_ENGAGED;
        station.setSelectorFluidReturn(Optional.of(intake));
        productionOrders.bindSelectorFluidReturn(stationRack.get(), intakeRack.get());
        selectors.markStale();
        setChanged();
        return ReturnInputBinding.BOUND;
    }

    /**
     * GameTests only (issue #91): the fluid return remembered for the selector station at {@code station} (what the
     * controller last saw of it, saved with the controller), empty when none is remembered.
     */
    public Optional<RackPosition> selectorFluidReturnSeenForTest(RackPosition station) {
        return Optional.ofNullable(selectors.lastSeen().get(station))
                .flatMap(SelectorStations.LastSeen::fluidReturnRack);
    }

    /**
     * GameTests only (issue #91, R8): the fluid line remembered for the selector station at {@code station}, empty for
     * an item line or none remembered.
     */
    public Optional<String> selectorSelectionFluidSeenForTest(RackPosition station) {
        return Optional.ofNullable(selectors.lastSeen().get(station))
                .flatMap(SelectorStations.LastSeen::selectionFluid);
    }

    /**
     * GameTests only (issue #91, R3): the items the return input of the selector station at {@code station} may store in
     * this tick (its view's expected set), empty without a view.
     */
    public Set<ItemKey> selectorExpectedForTest(RackPosition station) {
        return Optional.ofNullable(selectors.views().get(station)).map(SelectorStations.View::expected)
                .orElse(Set.of());
    }

    /**
     * GameTests only (issue #91, R3): the return input the selector side guards for the station at {@code station} in
     * this tick (its view's return rack), empty when it has none.
     */
    public Optional<RackPosition> selectorReturnRackForTest(RackPosition station) {
        return Optional.ofNullable(selectors.views().get(station)).flatMap(SelectorStations.View::returnRack);
    }

    /**
     * What releasing a selector station's hold came to (ADR-085, design §8).
     *
     * @param outcome what happened
     * @param item    the item the line goes on with ({@link Outcome#RELEASED}), or the one that is in the way
     */
    public record SelectorRelease(Outcome outcome, Optional<ItemKey> item, Optional<BlockPos> at) {
        public enum Outcome {
            RELEASED,
            /** The station holds nothing. */
            NO_HOLD,
            /** The station's buffer still holds items. */
            REFUSED_BUFFER,
            /** The return input still holds an item the station does not make. */
            REFUSED_RETURN,
            /** Slip mode: a Packager of the station still holds or queues a box ({@link #at()}). */
            REFUSED_PACKAGER,
            /** Slip mode: an inventory touching a Packager of the station holds a box of this station ({@link #at()}). */
            REFUSED_PORT
        }

        public SelectorRelease {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(at, "at");
        }

        public SelectorRelease(Outcome outcome, Optional<ItemKey> item) {
            this(outcome, item, Optional.empty());
        }
    }

    /**
     * Server: a player confirms that {@code station}'s line is checked (ADR-085, design §8): the hold is released
     * unless the station's buffer still holds items or its return input an unexpected one. The station keeps its
     * selection, so whatever is still in the line becomes surplus of the old product, never a new one.
     */
    public SelectorRelease releaseSelectorHold(WarehouseProductionBlockEntity station) {
        Objects.requireNonNull(station, "station");
        if (level == null || level.isClientSide || station.selectorHold().isEmpty())
            return new SelectorRelease(SelectorRelease.Outcome.NO_HOLD, Optional.empty());
        Optional<ItemKey> buffered = station.firstBufferedItem();
        if (buffered.isPresent())
            return new SelectorRelease(SelectorRelease.Outcome.REFUSED_BUFFER, buffered);
        Optional<RackPosition> rack = rackAt(station.getBlockPos());
        Optional<SelectorStations.View> view = rack.map(found -> selectors.views().get(found));
        Optional<ItemKey> unexpected = view.flatMap(selectors::unexpectedIn);
        if (unexpected.isPresent())
            return new SelectorRelease(SelectorRelease.Outcome.REFUSED_RETURN, unexpected);
        if (station.selectorMode() == SelectorMode.SLIPS) {
            SelectorRelease boxes = slipBoxesInTheWay(station);
            if (boxes != null)
                return boxes;
        }
        Optional<ItemKey> goesOn = station.selection().or(() -> station.selectorHold().map(SelectorHold::result));
        station.clearSelectorHold();
        selectors.invalidate();
        setChanged();
        return new SelectorRelease(SelectorRelease.Outcome.RELEASED, goesOn);
    }

    /**
     * Slip mode (design §8): a box of {@code station} that is still on its way out and could reach the factory after the
     * release, or {@code null}. A Packager of the station that holds or queues a box; an inventory touching one of those
     * Packagers (a package port, a chest) that holds a box whose slip names this station. Capability reads of at most
     * six Packagers and their six neighbours each; nothing is scanned.
     */
    @Nullable
    private SelectorRelease slipBoxesInTheWay(WarehouseProductionBlockEntity station) {
        BlockPos stationPos = station.getBlockPos();
        GlobalPos origin = GlobalPos.of(level.dimension(), stationPos);
        List<BlockPos> packagers = PackageHandover.packagersOf(level, stationPos);
        for (BlockPos packager : packagers) {
            if (!PackageHandover.packagersIdle(level, List.of(packager)))
                return new SelectorRelease(SelectorRelease.Outcome.REFUSED_PACKAGER, Optional.empty(),
                        Optional.of(packager));
        }
        for (BlockPos packager : packagers) {
            for (Direction side : Direction.values()) {
                BlockPos next = packager.relative(side);
                if (next.equals(stationPos) || packagers.contains(next) || !level.isLoaded(next))
                    continue;
                IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, next, side.getOpposite());
                if (handler == null)
                    continue;
                int slots = Math.min(handler.getSlots(), 256);
                for (int slot = 0; slot < slots; slot++) {
                    Optional<RecipeSlip> slip = RecipeSlip.read(handler.getStackInSlot(slot));
                    if (slip.isPresent() && slip.get().origin().equals(origin))
                        return new SelectorRelease(SelectorRelease.Outcome.REFUSED_PORT, Optional.empty(),
                                Optional.of(next));
                }
            }
        }
        return null;
    }

    /** The canonical address of a rack position of this aisle, e.g. {@code "A-05-01R"}; empty without a layout. */
    public Optional<String> stationAddress(RackPosition rack) {
        if (rack == null || layout == null)
            return Optional.empty();
        return layout.address(rack).map(StorageAddress::format);
    }

    /** The pattern of {@code patterns} that can make the most of {@code key} right now. */
    private Optional<AislePattern> bestProductionPattern(ItemKey key, List<AislePattern> patterns,
            ToLongFunction<ItemKey> available) {
        AislePattern best = null;
        long bestAmount = 0L;
        IngredientChoices<ItemKey> choices = ingredientChoices(patterns, available);
        FluidSupply<ItemKey> fluids = fluidSupplyFor(patterns, StockAccess.PLAYER);
        for (AislePattern candidate : patterns) {
            if (!candidate.pattern().produces(key))
                continue;
            long amount = ProduciblePlanner.producibleAmount(candidate.pattern(), available, choices, fluids,
                    fluidRoutesAt(fluids, candidate.station()));
            if (amount > bestAmount) {
                best = candidate;
                bestAmount = amount;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Server: the production orders' own tick — the machine taking ingredients out of a station, result items
     * arriving, timeouts and forgetting finished orders. Runs only while orders exist, at the dispatch cadence.
     */
    private void tickProductionOrders(long now) {
        boolean selecting = selectors.any();
        if (productionOrders.isEmpty() && !selecting)
            return;
        long timeout = productionTimeoutTicks();
        boolean changed = false;
        // The player's machine took the ingredients out of the station: that order now waits for its result. The
        // question is asked and answered <b>per order</b> — a station runs as many orders as it has patterns, and
        // only the order whose own ingredients have left the buffer may move on (§3.5.3).
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.state() == ProductionOrderState.DELIVERED && !stationStillHolds(order))
                changed |= productionOrders.ingredientsTaken(order.id(), now, timeout).isPresent();
        }
        // A step that times out ends its whole plan (M20): the order above it is waiting for something no machine is
        // going to make now. An order that is itself waiting for a step is not timed out at all — its deadline starts
        // over when that step ends (ProductionOrders#timeOut).
        // The Recipe Selector stations' pass (ADR-085, design §5.3): holds, quarantine, the line's switch and arm step.
        // Their queued and held orders do not time out (design §9).
        if (selecting)
            changed |= selectors.run(now);
        for (ProductionOrder<ItemKey, RackPosition> timedOut
                : productionOrders.timeOut(now, timeout, plannedWaits(selecting))) {
            onProductionOrderEnded(timedOut);
            changed = true;
        }
        changed |= pruneProductionOrders(now);
        if (changed)
            setChanged();
    }

    /**
     * The orders whose deadline does not run this pass for a reason the warehouse planned: the Recipe Selector stations'
     * queued and held orders (ADR-085, design §9), the tank lines' planned waits ({@link #tankWaits()}, issue #70) and
     * the fluid orders whose made fluid is held back at an intake ({@link #fluidResultWaits()}, issue #82).
     */
    private Set<UUID> plannedWaits(boolean selecting) {
        Set<UUID> tanks = tankWaits();
        // A fluid order whose made fluid waits at an intake for room or a tank crane (issue #82, ADR-096 P6).
        Set<UUID> fluids = fluidResultWaits();
        if (!fluids.isEmpty()) {
            Set<UUID> union = new HashSet<>(tanks);
            union.addAll(fluids);
            tanks = union;
        }
        if (!selecting)
            return tanks;
        Set<UUID> paused = selectors.paused();
        if (tanks.isEmpty())
            return paused;
        Set<UUID> union = new HashSet<>(paused);
        union.addAll(tanks);
        return union;
    }

    /**
     * Forgets the finished orders whose retention ran out ({@link ProductionOrders#prune}). With package mode on, what a
     * forgotten order still lets in stays in the drain ledger until it is used up (review fix: a slow line's late
     * results are not refused once the order is gone); with it off this is the prune alone.
     */
    private boolean pruneProductionOrders(long now) {
        if (!PackageModeGate.enabled()) {
            if (!packageDrain.isEmpty())
                packageDrain.clear();
            return productionOrders.prune(now, FINISHED_ORDER_RETENTION_TICKS) > 0;
        }
        List<ProductionOrder<ItemKey, RackPosition>> finished = new ArrayList<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.view()) {
            if (!order.isOpen())
                finished.add(order);
        }
        if (productionOrders.prune(now, FINISHED_ORDER_RETENTION_TICKS) <= 0)
            return false;
        Set<UUID> live = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.view())
            live.add(order.id());
        finished.removeIf(order -> live.contains(order.id()));
        packageDrain.forget(finished, live, this::emptyContainerOf);
        return true;
    }

    /**
     * Server: result items that arrived in the warehouse, per distinct result key of the open orders (one stock index
     * lookup each).
     * <p>
     * This runs on <b>every</b> tick rather than at the dispatch cadence, because it reads a level instead of counting
     * an event: anything that returns the level to the previous sample between two observations — the crane storing a
     * batch and a {@code RETRIEVE} taking exactly it back out again, a funnel emptying a chest — would be counted as
     * no progress at all, and the order would eventually time out although the machine worked perfectly (§3.5.3).
     * Observing every tick narrows that window to a single tick, at a cost of one map lookup per distinct result key,
     * bounded by {@code maxProductionOrders}; the expensive part of the order tick (block entity lookups, timeouts,
     * pruning) stays on the dispatch cadence in {@link #tickProductionOrders}.
     *
     * @return whether anything changed, i.e. whether the controller has to be saved
     */
    private boolean observeProductionResults(long now) {
        long timeout = productionTimeoutTicks();
        boolean changed = false;
        if (productionRestorePending) {
            productionRestorePending = false;
            productionOrders.restartDeadlines(now, timeout);
            // M20: a truncated or hand-edited save must not leave a step waiting for a parent that does not exist.
            // validatePlans answers for the whole broken chain itself (a step under a step whose own parent is gone is
            // broken too), so this is deliberately the per-order cleanup and not onProductionOrderEnded: a plan that the
            // save data does not describe any more must not be "failed" as though a machine had let it down.
            // It can arm no safety stop either — a step is never an automatic order, it has delivered nothing when it is
            // cancelled here, and a save-integrity failure is no evidence about anybody's machine (ADR-027, ADR-032).
            for (ProductionOrder<ItemKey, RackPosition> broken : productionOrders.validatePlans(now)) {
                changed = true;
                if (!broken.isOpen())
                    onProductionOrderFinished(broken);
            }
        }
        Set<ItemKey> results = new HashSet<>();
        // Item orders only: a fluid order never counts a stock level (ProductionOrder#countsStockLevels, issue #82).
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open())
            order.itemResult().ifPresent(results::add);
        for (ItemKey result : results) {
            // Items the warehouse really stored out of one of its inputs since the last observation are already
            // counted (onCraneDelivered) and are in this level too: crediting them a second time would complete an
            // order nothing was made for (M15 part 2).
            long arrived = storedCredits.getOrDefault(result, 0L);
            // Only an order that really changed marks the controller dirty: observing an unchanged stock level must
            // not save the chunk on every tick for as long as an order is open.
            for (ProductionOrder<ItemKey, RackPosition> observed
                    : productionOrders.observeResult(result, stock.count(result), now, timeout, arrived)) {
                changed = true;
                if (observed.state() == ProductionOrderState.COMPLETE)
                    onProductionOrderFinished(observed);
            }
        }
        // The credits are per observation window: whatever was not consumed here belonged to a level rise that has
        // already been seen, or to an order that has since closed.
        storedCredits.clear();
        return changed;
    }

    /**
     * Server: result items of a production order really arrived in the warehouse — the crane stored them out of one of
     * this aisle's warehouse inputs, which is the route the product of a pattern takes back into the racks
     * ({@code docs/warehouse-system.md} §3.5).
     * <p>
     * This is the <b>only</b> channel an automatic restock order is completed by, and that is the whole of the safety
     * stop (M15 part 2, ADR-026): a rise of the stock index says nothing about where the items came from, so a barrel
     * tipped into a rack, an unrelated farm or a player taking the product out and putting it back would otherwise
     * complete an order whose ingredients a machine had swallowed — and the rule would go on feeding that machine.
     */
    private void onResultStored(ItemKey key, int delivered, Optional<RackPosition> source) {
        long timeout = productionTimeoutTicks();
        ProductionOrders.Observation<ItemKey, RackPosition> observed =
                productionOrders.observeStored(key, delivered, level.getGameTime(), timeout, source);
        if (observed.isEmpty())
            return;
        selectors.invalidate();
        if (observed.credited() > 0L)
            storedCredits.merge(key, observed.credited(), Long::sum);
        for (ProductionOrder<ItemKey, RackPosition> order : observed.changed()) {
            if (order.state() == ProductionOrderState.COMPLETE)
                onProductionOrderFinished(order);
        }
        setChanged();
    }

    /**
     * Server: {@code delivered} millibuckets of the fluid {@code job} collected out of a Fluid Intake landed in a bay
     * (issue #82, ADR-096): credited once to the open orders that make that fluid, ranked like item arrivals
     * ({@link ProductionOrders#observeStoredFluid}). The job's source, the intake, goes with it: a selector-bound fluid
     * order is credited only from its own fluid return (issue #91, ADR-099). A fluid with data components is no pattern's result and credits
     * nothing. A completed order ends like one completed by items.
     */
    private void onFluidResultStored(TransportJob<ItemKey, RackPosition> job, int delivered) {
        if (level == null || productionOrders.isEmpty())
            return;
        Optional<FluidKey> fluid = TankJobs.fluidOf(job)
                .filter(key -> key.equals(FluidKey.of(key.getFluid())));
        if (fluid.isEmpty())
            return;
        ProductionOrders.Observation<ItemKey, RackPosition> observed = productionOrders.observeStoredFluid(
                PatternFluids.idOf(fluid.get().getFluid()), delivered, level.getGameTime(),
                productionTimeoutTicks(), Optional.of(job.source()));
        if (observed.isEmpty())
            return;
        for (ProductionOrder<ItemKey, RackPosition> order : observed.changed()) {
            if (order.state() == ProductionOrderState.COMPLETE)
                onProductionOrderFinished(order);
        }
        setChanged();
    }

    /**
     * Server: {@code delivered} items of {@code key} were stored that are <b>nobody's product</b>, a returned empty
     * container (ADR-089): the stock-level channel must not count their rise either, or an open order for that item
     * would complete without its machine. Only noted while such an order is open; the next observation uses it up.
     */
    private void discountStockRise(ItemKey key, int delivered) {
        if (productionOrders.open().stream().anyMatch(order -> order.makes(Made.item(key))))
            storedCredits.merge(key, (long) delivered, Long::sum);
    }

    /**
     * Server: {@code delivered} result items of {@code key} the crane carried out of the warehouse input {@code source}
     * into an accepting port instead of storing them. Only a Recipe Selector order whose return input is {@code source}
     * counts them ({@link ProductionOrders#observeDiverted}); {@code storedCredits} is left alone, because the stock
     * level never rose.
     * <p>
     * The credit only lets the line go on (re-review fix). What the order was <i>for</i> did not happen, because the
     * items never reached the racks, so the two things an unfulfilled order does still happen here, for the diverted
     * part only: a request that waited for these items is reduced by them ({@link #reduceRequestForShortfall}), and a
     * stock rule's own order stops its rule ({@link StockRulePause.Cause#DIVERTED}), or it would order again and again
     * and feed the port with no end (M17, ADR-027).
     */
    private void onSelectorResultDiverted(ItemKey key, int delivered, RackPosition source) {
        if (productionOrders.isEmpty())
            return;
        Map<UUID, ProductionOrder<ItemKey, RackPosition>> before = new HashMap<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.selectorBound() && order.makes(Made.item(key)))
                before.put(order.id(), order);
        }
        ProductionOrders.Observation<ItemKey, RackPosition> observed = productionOrders.observeDiverted(key, delivered,
                level.getGameTime(), productionTimeoutTicks(), source);
        if (observed.isEmpty())
            return;
        selectors.invalidate();
        boolean restockDiverted = false;
        for (ProductionOrder<ItemKey, RackPosition> order : observed.changed()) {
            ProductionOrder<ItemKey, RackPosition> was = before.get(order.id());
            long diverted = was == null ? 0L : Math.max(0L, order.produced() - was.produced());
            // Only what was promised and still owed: a pattern's surplus was promised to nobody (§3.5.3).
            long owed = was == null ? 0L : Math.min(diverted, was.unfulfilledPromise());
            if (owed > 0L)
                order.backingRequest().ifPresent(id -> reduceRequestForShortfall(id,
                        (int) Math.min(Integer.MAX_VALUE, owed)));
            restockDiverted |= diverted > 0L && order.isRestock();
            if (order.state() == ProductionOrderState.COMPLETE)
                onProductionOrderFinished(order);
        }
        if (restockDiverted)
            pauseProduction(key, StockRulePause.Cause.DIVERTED, 0L);
        setChanged();
    }

    /**
     * Whether the production station of {@code order} still holds any of its ingredients. A station that is not loaded
     * answers true, so an order never advances past "delivered" on a guess.
     */
    private boolean stationStillHolds(ProductionOrder<ItemKey, RackPosition> order) {
        if (level == null || layout == null)
            return true;
        BlockPos pos = layout.rackPos(order.station());
        if (!level.isLoaded(pos))
            return true;
        if (!(level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station) || station.isRemoved())
            return false;
        Set<ItemKey> keys = new HashSet<>();
        for (SupplyLine<ItemKey> line : order.lines())
            keys.add(line.key());
        return station.holdsAnyOf(keys);
    }

    /**
     * A production order <b>ended</b>, in the one place that answers for the whole of it: its own cleanup
     * ({@link #onProductionOrderFinished}) and, when it did not complete, the rest of the production plan it belonged
     * to ({@link #failProductionPlan}).
     * <p>
     * A <b>completed</b> order never touches its plan: completing is precisely what unblocks the order above it.
     */
    private void onProductionOrderEnded(ProductionOrder<ItemKey, RackPosition> order) {
        onProductionOrderFinished(order);
        if (order.state() != ProductionOrderState.COMPLETE)
            failProductionPlan(order);
    }

    /**
     * An order of a production plan ended badly, so the rest of that plan ends with it (M20, issue #4, ADR-032):
     * <b>every open order above it is cancelled</b> — it is waiting for something no machine is going to make now — and
     * every other open order of the plan is cancelled if it has handed nothing over, or detached and left running if its
     * ingredients are already at a machine ({@link ProductionOrders#failPlan}).
     * <p>
     * Every order this ends goes through the ordinary {@link #onProductionOrderFinished}, so a crane that is fetching
     * for it aborts before the pick or reroutes what it already holds back into storage, a request waiting for it is
     * given its promise back, and an order that really did lose a batch arms the safety stop for its own item. The
     * item-conservation invariant is untouched throughout: nothing is invented and nothing is taken back out of a
     * machine.
     * <p>
     * The plan's whole unrecovered total is logged as one number, because that is what a player has to be told
     * ({@code docs/warehouse-system.md} §3.5.4); the same number is on {@link ProductionOrders#unrecoveredOf} for the
     * screens.
     */
    private void failProductionPlan(ProductionOrder<ItemKey, RackPosition> node) {
        if (level == null)
            return;
        Map<UUID, ProductionOrder<ItemKey, RackPosition>> before = new HashMap<>();
        for (ProductionOrder<ItemKey, RackPosition> member : productionOrders.planOf(node.id()))
            before.put(member.id(), member);
        ProductionOrders.PlanFailure<ItemKey, RackPosition> failure =
                productionOrders.failPlan(node.id(), level.getGameTime());
        if (failure.isEmpty())
            return;
        // A Recipe Selector order of the plan that had handed something over was trimmed, not ended (ADR-085).
        for (ProductionOrder<ItemKey, RackPosition> detached : failure.detached()) {
            ProductionOrder<ItemKey, RackPosition> was = before.get(detached.id());
            if (was != null && detached.selectorBound() && detached.resultAmount() != was.resultAmount())
                onProductionOrderTrimmed(was, detached);
        }
        // Not onProductionOrderEnded: failPlan has already answered for the whole plan in one pass, so every order it
        // ended needs its own cleanup and nothing more.
        for (ProductionOrder<ItemKey, RackPosition> cancelled : failure.cancelled())
            onProductionOrderFinished(cancelled);
        setChanged();
        markChunkKeepDirty(); // M19: the aisle may have nothing left to do
        Wareworks.LOGGER.info("Production plan at {} ended: the order for {} {}, so {} more were cancelled, {} were "
                + "left running and {} ingredient items were not recovered", worldPosition, node.made(),
                node.state().name().toLowerCase(java.util.Locale.ROOT), failure.cancelled().size(),
                failure.detached().size(), failure.unrecovered());
    }

    /**
     * A production order ended. The crane stops fetching for it, and the request that waited for its result gets back
     * what this order <b>promised</b> it and will never deliver, so that request does not wait for items nobody will
     * ever make. <b>Items are never invented and never taken back</b>: ingredients already handed to a machine stay
     * where they are ({@code docs/warehouse-system.md} §3.5.4).
     * <p>
     * A completed order needs no special case: it produced its whole promise, so
     * {@code ProductionOrder#unfulfilledPromise} is 0 and nothing is given back.
     * <p>
     * This is the per-order half; {@link #onProductionOrderEnded} is the one that also ends the order's plan.
     */
    private void onProductionOrderFinished(ProductionOrder<ItemKey, RackPosition> order) {
        cancelSupplyJobsOf(order);
        // A Recipe Selector order that ended with ingredients in the line stops its station (ADR-085, I5).
        selectors.orderEnded(order, level == null ? 0L : level.getGameTime());
        markChunkKeepDirty(); // M19: one fewer order, so the aisle may be idle now
        // The safety stop (M15 part 2, widened by M20): an order ended with ingredients already in a machine and
        // nothing coming back. Those items are unrecoverable, so the warehouse stops making that item and waits for the
        // player rather than feeding the same machine again. An order that gave up while the crane was still fetching
        // cost nothing and never pauses anything (ProductionOrder#endedWithLostIngredients).
        //
        // M15 armed this only for an order the warehouse had started by itself, because that was the only order it
        // repeated. A plan repeats just as well — a click, a redstone pulse or a rule can all send the same chain into
        // the same machine again — so the first loss of ANY order now stops that item for everyone, and the pause's
        // cause is what says which kind of order it was (StockRulePause.Cause, ADR-032).
        // A fluid order's safety stop is keyed by its fluid, never by the bucket (ADR-096 P4): the item pause would stop
        // an item pattern whose result is that filled bucket.
        if (order.endedWithLostIngredients()) {
            StockRulePause.Cause cause = StockRulePause.Cause.of(order.isRestock(),
                    order.state() == ProductionOrderState.CANCELLED);
            if (order.makesFluid())
                pauseFluidProduction(order.resultFluid().orElseThrow(), cause, order.lostIngredients());
            else
                pauseProduction(order.result(), cause, order.lostIngredients());
        }
        // Only what production promised this request, never the whole run: a pattern makes whole runs, so the surplus
        // of an order was promised to nobody, and taking it off the request would strip that request of items the
        // aisle really holds — or delete it outright when the shortfall reaches its remaining amount (§3.5.3).
        long owed = order.unfulfilledPromise();
        if (owed > 0)
            order.backingRequest().ifPresent(id -> reduceRequestForShortfall(id,
                    (int) Math.min(Integer.MAX_VALUE, owed)));
    }

    /**
     * Production that request {@code id} waited for fell short by {@code owed} items: the request is reduced by that
     * much, and when it goes to a warehouse terminal, the list orders there that share it take the shortfall off their
     * own made part first ({@code WarehouseTerminalBlockEntity#onRequestShortfall}, issue #24 review fix). A player's
     * click merged into an order's portion is credited after the order's lines, so without that the order would be
     * credited the click's items and the click would get nothing; an order makes its loss up with its next portion.
     */
    private void reduceRequestForShortfall(UUID id, int owed) {
        Optional<RetrievalRequest<ItemKey, BlockPos>> before = requests.get(id);
        reduceRequest(id, owed);
        if (before.isEmpty() || level == null)
            return;
        BlockPos destination = before.get().destination();
        // Never a chunk load for this: an unloaded terminal's orders are left as they are, which is what they were
        // before the hook existed, and the request was reduced either way.
        if (level.isLoaded(destination) && level.getBlockEntity(destination) instanceof WarehouseTerminalBlockEntity
                terminal)
            terminal.onRequestShortfall(id, owed);
    }

    /**
     * Stops a crane job that is fetching an ingredient for {@code order}: before the pick it aborts, after it the held
     * items are rerouted back into storage ({@link CraneDispatch#onOwnersCancelled}). Without this the crane finished
     * the trip of an order that had already ended and dropped its ingredients into the machine's buffer
     * ({@code docs/warehouse-system.md} §3.5.4).
     */
    private void cancelSupplyJobsOf(ProductionOrder<ItemKey, RackPosition> order) {
        Set<UUID> lines = new HashSet<>();
        for (SupplyLine<ItemKey> line : order.lines())
            lines.add(line.id());
        dispatch.onOwnersCancelled(lines);
    }

    /**
     * Takes {@code amount} items off a request without counting them as delivered; releases it if nothing remains. A
     * crane job that was planned for more than what is left and has not picked yet is cancelled, so it cannot fetch the
     * items that were just given back ({@link CraneDispatch#onRequestReduced}).
     */
    private void reduceRequest(UUID id, int amount) {
        if (amount <= 0)
            return;
        Optional<RetrievalRequest<ItemKey, BlockPos>> before = requests.get(id);
        if (before.isEmpty())
            return;
        Optional<RetrievalRequest<ItemKey, BlockPos>> after = requests.reduce(id, amount);
        if (after.isEmpty()) {
            onRequestsGone(List.of(before.get()));
        } else {
            dispatch.onRequestReduced(id, after.get().remaining());
            // The backstop (issue #24 review fix): production never owes a request more than it still waits for, so
            // a shortfall later can never take off more than is left of it.
            productionOrders.clampPromises(id, after.get().remaining());
        }
        setChanged();
        markChunkKeepDirty(); // M19: what the aisle has to do changed
    }

    /**
     * Requests are gone — cancelled, pruned with their output, or reduced to nothing. No production order may go on
     * naming one of them ({@code ProductionOrders#detachRequest}: it keeps running, and its result lands in stock),
     * their reservations stop backing a request and a crane job serving one is cancelled.
     */
    private void onRequestsGone(List<RetrievalRequest<ItemKey, BlockPos>> gone) {
        for (RetrievalRequest<ItemKey, BlockPos> request : gone)
            productionOrders.detachRequest(request.id());
        dispatch.onRequestsCancelled(gone);
        markChunkKeepDirty(); // M19: what the aisle has to do changed
    }

    private static int configuredMaxProductionOrders() {
        return Math.max(ProductionOrders.MIN_OPEN_ORDERS, WareworksConfig.maxProductionOrders());
    }

    private static long productionTimeoutTicks() {
        return Math.max(1, WareworksConfig.productionOrderTimeoutTicks());
    }

    // --- retrieval requests --------------------------------------------------------------------------------------

    /**
     * Server: what a player's request for {@code amount} items of {@code key} would cost across the boundaries a stock
     * keeper set — the question a warehouse terminal asks before it makes the request ({@code docs/warehouse-system.md}
     * §3.6.6, M15 part 2).
     * <p>
     * It measures; {@link RequestConfirmation#of} decides. Everything it measures is measured the way
     * {@link #request(BlockPos, ItemKey, int, int, StockAccess)} measures it — the same availability, the same pattern
     * choice, the same run count — so the question names exactly what the request would then do. A player is never
     * <b>refused</b> any of it ({@link StockAccess#PLAYER}); being told the number is the whole point.
     * <p>
     * <b>Cost.</b> An aisle without a governing rule answers after one integer read: no rule can be crossed, so
     * nothing is measured at all. A ruled item that is simply in stock costs one {@link #stockLevelsOf} — whose
     * {@link StockLevels#available()} is the very number the request would be clamped with — and nothing else: neither
     * the aisle's patterns nor the ingredients' availability are resolved, because a request that stays inside the
     * racks can spend no ingredient (M15 review fix). Only a request that would have to <b>produce</b> something walks
     * the patterns, and then once per click — never per tick.
     * <p>
     * A terminal does not call this and then make the request: it makes the request with what the player accepted, and
     * the request measures the question from its own snapshot
     * ({@link #request(BlockPos, ItemKey, int, int, StockAccess, RequestAcknowledgement)}), so the two can never
     * disagree and the snapshot is built once. This entry point is for asking without requesting.
     */
    public RequestConfirmation<ItemKey> confirmationFor(ItemKey key, int amount) {
        Objects.requireNonNull(key, "key");
        long wantedByClick = Math.max(0, amount);
        StockRules<ItemKey> rules = stockRules();
        if (level == null || level.isClientSide || isRemoved() || layout == null || wantedByClick < 1
                || rules.governingCount() == 0)
            return RequestConfirmation.none(key, wantedByClick);
        StockLevels levels = stockLevelsOf(key);
        if (wantedByClick <= levels.available())
            return confirmationFrom(key, wantedByClick, levels, null, NOTHING_AVAILABLE);
        // What the ingredients of a production order are worth to this request: a player's availability, i.e. with no
        // reserve taken off — which is precisely why the reserved part of it has to be named rather than subtracted.
        List<AislePattern> patterns = aislePatterns();
        ToLongFunction<ItemKey> ingredients = StockAvailability.of(rules, StockAccess.PLAYER, availabilityLookup());
        ProductionPlan<ItemKey, RackPosition> plan = planProduction(productionPlanInput(patterns, ingredients), key,
                wantedByClick - levels.available()).flatMap(ProductionPlanResult::plan).orElse(null);
        return confirmationFrom(key, wantedByClick, levels, plan, ingredients);
    }

    /**
     * {@link #confirmationFor} measured against a snapshot the caller has already taken: the <b>plan</b> the request
     * would create and what an ingredient is worth to this request.
     * <p>
     * Measuring it over the plan is what keeps the question honest once a chain can be ordered (M20, ADR-032): the
     * reserve warning names every item the whole chain takes <b>out of the racks</b>
     * ({@link ProductionPlan#leafDemand()}), which may be an item two steps away from the one that was clicked, and the
     * maximum is judged against what the plan's root really makes. It is the very plan the click then creates, so the
     * question and what happens cannot disagree.
     * <p>
     * {@code plan} and {@code ingredientAvailability} are only consulted when the request reaches past the racks, so an
     * in-stock request may be given {@code null} and {@link #NOTHING_AVAILABLE}.
     */
    private RequestConfirmation<ItemKey> confirmationFrom(ItemKey key, long wantedByClick, StockLevels levels,
            @Nullable ProductionPlan<ItemKey, RackPosition> plan, ToLongFunction<ItemKey> ingredientAvailability) {
        StockRules<ItemKey> rules = stockRules();
        // An aisle with no governing rule can cross no boundary a keeper set — but it can still have items *made*,
        // which is the one thing a list order's portion has to be agreed to first (M23, issue #19,
        // RequestConfirmation#required(RequestScope)). So the cheap answer is only given when nothing would be
        // produced either; a plain click is unaffected, because its question never looks at that number.
        if (wantedByClick < 1 || (rules.governingCount() == 0 && (plan == null || wantedByClick <= levels.available())))
            return RequestConfirmation.none(key, Math.max(0L, wantedByClick));
        // Only a request that reaches past the racks can start a plan at all, and nothing is produced without one.
        if (plan == null || wantedByClick <= levels.available())
            return RequestConfirmation.ofPlan(rules, key, Math.min(wantedByClick, levels.available()), levels, 0L,
                    Map.of(), NOTHING_AVAILABLE);
        return RequestConfirmation.ofPlan(rules, key, wantedByClick, levels, plan.root().output(), plan.leafDemand(),
                ingredientAvailability);
    }

    /**
     * Server: a retrieval request with no amount cap of its own, i.e. bounded only by {@link #availableStock}; see
     * {@link #request(BlockPos, ItemKey, int, int)}.
     * <p>
     * Both station entry points pass a cap of their own (a terminal {@code maxTerminalRequestAmount}, an output
     * {@code WarehouseOutputBlockEntity#maxRequestAmount()}), because a repeated request merges into the open one and
     * an unbounded merge would let one station promise a whole item type (§7.2). This overload is for callers that
     * bound the amount themselves, such as GameTests.
     */
    public RequestResult request(BlockPos outputPos, ItemKey key, int amount) {
        return request(outputPos, key, amount, RequestQueue.NO_AMOUNT_LIMIT);
    }

    /**
     * Server: a retrieval request made on a player's behalf, i.e. one a stock rule's reserve does not hold back; see
     * {@link #request(BlockPos, ItemKey, int, int, StockAccess)}.
     * <p>
     * The warehouse's own automation passes {@link StockAccess#AUTOMATION} instead. This overload keeps the meaning
     * every caller had before M15 — nothing was ever held back from anyone — so no existing behaviour changes.
     */
    public RequestResult request(BlockPos outputPos, ItemKey key, int amount, int maxRemainingPerRequest) {
        return request(outputPos, key, amount, maxRemainingPerRequest, StockAccess.PLAYER);
    }

    /**
     * Server: a retrieval request for up to {@code amount} items of {@code key} (exact item identity), to be delivered
     * to the output station at {@code outputPos} ({@code docs/warehouse-system.md} §7.2).
     * <p>
     * Rejected with {@link RequestRejection#NO_CONTROLLER} unless the controller has an aisle and {@code outputPos} holds
     * an aligned warehouse output at one of its rack positions (checked live with one block entity lookup, so a station
     * placed this tick already counts). The amount is clamped to {@link #availableStock}; nothing available gives
     * {@link RequestRejection#NOT_IN_STOCK}, {@code maxOpenRequestsPerOutput} open requests for this output give
     * {@link RequestRejection#OUTPUT_FULL}, {@code maxOpenRequests} open requests give {@link RequestRejection#QUEUE_FULL}.
     * <p>
     * <b>Repeated requests merge</b> (ADR-020): when this station already has an open request for {@code key}, the
     * accepted amount grows that request instead of queueing a second one. Ten clicks for one item are therefore one
     * request the crane serves in one trip. A merge takes no queue slot, so the two queue caps cannot refuse it;
     * {@code maxRemainingPerRequest} bounds the <b>merged</b> remaining amount and gives
     * {@link RequestRejection#REQUEST_FULL} when nothing fits any more. Because {@link #availableStock} already subtracts
     * what the open requests promise, the stock clamp applies to the merged total as well. A grown request keeps its
     * queue position until it has been served once and then moves behind the waiting requests, so repeatedly topping one
     * up cannot starve the other stations (§7.2 "fairness").
     *
     * <p>
     * <b>Stock rules</b> (M15, issue #3) enter here and nowhere else on the request side: the availability the queue
     * clamps with is {@link StockAvailability}, so a rule's reserve holds items back from
     * {@link StockAccess#AUTOMATION} — a redstone-triggered output request — while a {@link StockAccess#PLAYER} at a
     * terminal is still served down to the last item and told in the row that it goes below the reserve. Because the
     * wrapped availability already subtracts what the open requests promise, the reserve bounds a <b>merged</b>
     * request exactly as it bounds a new one (ADR-020). The <b>ingredients</b> of a production order this request
     * starts are measured against the same reserve, so automation cannot reach reserved items through a pattern.
     *
     * @param maxRemainingPerRequest largest amount one request of this station may wait for, at least 1
     *                               ({@link RequestQueue#NO_AMOUNT_LIMIT} for no cap of its own)
     * @param access                 who is asking: the warehouse's own automation stops at a rule's reserve, a player
     *                               may take it
     * @throws IllegalArgumentException if {@code amount < 1} or {@code maxRemainingPerRequest < 1}
     */
    public RequestResult request(BlockPos outputPos, ItemKey key, int amount, int maxRemainingPerRequest,
            StockAccess access) {
        // ANY never raises a question, so there is always a result to unwrap: an output's redstone request and a
        // GameTest ask nobody, and a rule's reserve refuses them at the queue rather than in a dialog.
        return request(outputPos, key, amount, maxRemainingPerRequest, access, RequestAcknowledgement.ANY).result()
                .orElseThrow();
    }

    /**
     * Server: {@link #request(BlockPos, ItemKey, int, int, StockAccess)} that may <b>ask first</b> (M15 part 2,
     * issue #3): when the click crosses a boundary a stock keeper set and {@code acknowledged} does not already cover
     * it, nothing at all is requested and the question is returned instead ({@link TerminalRequestOutcome}).
     * <p>
     * The question is measured from the <b>same snapshot</b> the order would be started against — one walk of the
     * aisle's patterns, one availability lookup, one set of levels — so what the player is told and what then happens
     * cannot differ, and a click costs that snapshot once rather than twice ({@code docs/warehouse-system.md} §3.6.6).
     * <p>
     * <b>The part that has to be made is a whole chain</b> (M20, issue #4, ADR-032). It is worked out here, from that
     * same snapshot: either every step of it becomes an ordinary production order <b>in this tick</b>, children first,
     * each naming the parent supply line it feeds ({@link #startProductionPlan}), or nothing is created at all and the
     * click is refused with a reason that <b>names the item</b> in the way ({@link RequestResult#refusal()},
     * {@link RequestResult#about()}). There is no window in between, which is why a chain that cannot be finished never
     * gets as far as a crane trip. A chain of one step is an ordinary single-level order and behaves exactly as it did
     * before M20.
     *
     * @param acknowledged what the player has already accepted; {@link RequestAcknowledgement#ANY} asks nothing and
     *                     {@link RequestAcknowledgement#NONE} is a plain click
     */
    public TerminalRequestOutcome request(BlockPos outputPos, ItemKey key, int amount, int maxRemainingPerRequest,
            StockAccess access, RequestAcknowledgement acknowledged) {
        return request(outputPos, key, amount, maxRemainingPerRequest, access, acknowledged, RequestScope.CLICK);
    }

    /**
     * Server: {@link #request(BlockPos, ItemKey, int, int, StockAccess, RequestAcknowledgement)} made for a
     * {@link RequestScope} (M23, issue #19, ADR-036; the craft order's {@link RequestScope#CRAFT} since issue #24).
     * <p>
     * <b>A portion of a list order is not a new kind of request.</b> It takes this very method, with the same
     * clamping, the same merging (ADR-020), the same reserves, maxima, filters, priorities, chains, safety stop and
     * full-destination skip, which leaves the request open; nothing downstream can tell it from a click. The scope
     * changes exactly two things,
     * both in {@code core.terminal}: whether a request that would have items <b>made</b> has to be agreed to first
     * ({@link RequestConfirmation#required(RequestScope)} — a list order starts production while nobody is at the
     * terminal), and whether an answer has to name that number
     * ({@link RequestAcknowledgement#covers(RequestConfirmation, RequestScope)}).
     * <p>
     * It also hands the measured cost back on success ({@link TerminalRequestOutcome#cost()}), because a list order
     * has to spend its consent budget down by what the portion really cost. That measurement is the question this
     * method takes anyway whenever {@code acknowledged} is not {@link RequestAcknowledgement#ANY}, so it is free.
     */
    public TerminalRequestOutcome request(BlockPos outputPos, ItemKey key, int amount, int maxRemainingPerRequest,
            StockAccess access, RequestAcknowledgement acknowledged, RequestScope scope) {
        Objects.requireNonNull(outputPos, "outputPos");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(acknowledged, "acknowledged");
        Objects.requireNonNull(scope, "scope");
        if (amount < 1)
            throw new IllegalArgumentException("amount must be at least 1: " + amount);
        if (level == null || level.isClientSide || isRemoved() || layout == null
                || !isRequestDestination(layout, outputPos))
            return TerminalRequestOutcome.of(RequestResult.rejected(RequestRejection.NO_CONTROLLER));
        requests.setMaxOpenRequests(configuredMaxOpenRequests());
        requests.setMaxOpenRequestsPerDestination(Math.max(RequestQueue.MIN_OPEN_REQUESTS,
                WareworksConfig.maxOpenRequestsPerOutput()));
        // What the aisle really holds, and what its production patterns could still make of what it holds. A request
        // may ask for both: the stock part is served at once, the produced part as it arrives through a warehouse
        // input, by ordinary RETRIEVE jobs serving this very request (§3.5, ADR-024).
        StockLevels levels = stockLevelsOf(key);
        long inStock = levels.available();
        // What this taker may have of that stock: everything for a player, everything above a rule's reserve for the
        // warehouse's own automation (M15). Without a rule for the key the two are the same number. In package mode a
        // package rule's reserve over the box's address group bounds automation as well (issue #40); with it off, or
        // for anything but a box, takerStock is inStock.
        long takerStock = Math.min(inStock, packageAvailableTo(access, key));
        long claimable = stockRules().availableTo(access, key, takerStock);
        // One pass over the aisle's patterns for every production question this request asks — what could be made, at
        // which station, and what its ingredients are still worth. Asking each of them separately resolved every
        // production station's block entity again per click (§3.5.2).
        List<AislePattern> patterns = aislePatterns();
        // The ingredients are governed by the same reserve as the stock (M15 review fix): a rule's reserve holds items
        // back from the warehouse's own automation, and spending them as the ingredients of an order this very request
        // starts would be exactly that — automation taking the reserved items, one step removed. Measured once and
        // used for both questions, so what is promised and what is then ordered agree.
        ToLongFunction<ItemKey> ingredients = StockAvailability.of(stockRules(), access, availabilityLookup());
        // Everything beyond what this taker may claim out of the racks has to be made, and the WHOLE chain that would
        // make it is worked out here, once, from this very snapshot (M20, issue #4, ADR-032). Either every step of it
        // can be created or the click is refused with a reason that names the item in the way — nothing moves in
        // between, so the crane never starts carrying logs for a chest the aisle could not have finished.
        ProductionPlanInput<ItemKey, RackPosition> planInput = productionPlanInput(patterns, ingredients, access);
        Optional<ProductionPlanResult<ItemKey, RackPosition>> planned = planProduction(planInput, key,
                amount - claimable);
        ProductionPlan<ItemKey, RackPosition> plan = planned.flatMap(ProductionPlanResult::plan).orElse(null);
        // Decision 3: a redstone port may start a chain, but only one at a time. A lever is an unattended, repeating
        // trigger, so the M17 "one open request at a time" rule is extended to plans — the stock part of the request is
        // served as usual, the second chain is not started.
        boolean planBusy = plan != null && !plan.isSingleLevel() && access == StockAccess.AUTOMATION
                && hasOpenProductionPlan(outputPos);
        if (planBusy)
            plan = null;
        // What this click would cross, measured over that very plan. Nothing is promised until it is covered.
        // The measurement is kept: a list order spends its consent budget down by what the portion really cost (M23).
        RequestConfirmation<ItemKey> measured = null;
        if (!acknowledged.any()) {
            RequestConfirmation<ItemKey> question = confirmationFrom(key, amount, levels, plan, ingredients);
            if (!acknowledged.covers(question, scope))
                return TerminalRequestOutcome.asking(question);
            measured = question;
        }
        // What the queue may promise beyond the racks is what the plan really offers, not what a pattern could make in
        // the abstract: the plan is the only thing that knows whether the chain behind it holds.
        long producible = plan == null ? 0L : plan.rootPromise();
        RequestQueue.AddResult<ItemKey, BlockPos> added = requests.add(key, amount, outputPos.immutable(),
                StockAvailability.forRequest(stockRules(), access,
                        candidate -> candidate.equals(key) ? takerStock : availableStock(candidate), key, producible),
                maxRemainingPerRequest);
        if (added.request().isEmpty()) {
            return TerminalRequestOutcome.of(switch (added.rejection().orElseThrow()) {
                case QUEUE_FULL -> RequestResult.rejected(RequestRejection.QUEUE_FULL);
                case DESTINATION_FULL -> RequestResult.rejected(RequestRejection.OUTPUT_FULL);
                case NOTHING_AVAILABLE -> nothingAvailable(key, patterns, access, planned.orElse(null), planBusy);
                case REQUEST_FULL -> RequestResult.rejected(RequestRejection.REQUEST_FULL);
            });
        }
        RetrievalRequest<ItemKey, BlockPos> accepted = added.request().get();
        int granted = added.accepted();
        // Everything beyond what this taker may claim from the racks has to be made, not fetched. Measured against
        // the claimable amount rather than the whole stock, so items a reserve holds back are not silently counted as
        // served (M15).
        int fromProduction = (int) Math.max(0L, granted - claimable);
        // A pattern makes whole runs, so an order may yield more than was asked for; that surplus simply lands in
        // stock. What this request waits for — and what it gets back if the order fails — is never more than what it
        // asked for, which the order records as its promise (§3.5.3).
        ProductionPlan<ItemKey, RackPosition> creating = fromProduction > 0 && plan != null
                ? planFor(planInput, key, fromProduction, plan) : null;
        int producing = creating == null ? 0 : startProductionPlan(creating, accepted.id());
        if (producing < fromProduction) {
            // No order could be started after all, or a smaller one: give the request back what will never be made,
            // instead of leaving it waiting for items nobody produces.
            reduceRequest(accepted.id(), fromProduction - producing);
            granted -= fromProduction - producing;
        }
        if (granted < 1)
            return TerminalRequestOutcome.of(nothingAvailable(key, patterns, access, planned.orElse(null), planBusy));
        setChanged();
        markChunkKeepDirty(); // M19: an open request is work
        // A click the racks served only part of keeps the plan refusal that says why the rest could not be made (M20
        // review fix): "Oak Log is missing" takes the status row from "Requested Chest x2" then, because that is the half
        // a player can act on, and it would otherwise be computed and thrown away in the same tick.
        // A plan the planner made smaller than the click says the same about the part it cut off (issue #42): "Cobbled
        // Deepslate is missing", or the item budget it ran into, instead of a silent "producing 40".
        ProductionPlanResult<ItemKey, RackPosition> shortfall = granted < amount ? planned.orElse(null) : null;
        Optional<PlanRefusal> shortReason = shortfall == null ? Optional.empty()
                : shortfall.refusal().or(shortfall::limit);
        Optional<ItemKey> shortAbout = shortfall == null ? Optional.empty()
                : shortfall.refusal().isPresent() ? shortfall.about() : shortfall.limitAbout();
        return TerminalRequestOutcome.of(RequestResult.accepted(requests.get(accepted.id()).orElse(accepted), granted,
                added.merged(), producing, shortReason, shortAbout), measured);
    }

    /**
     * The plan for exactly {@code needed} result items: {@code offered} itself when that is what it promises, and
     * otherwise the same chain worked out again for the smaller amount.
     * <p>
     * The queue may grant less than the plan offered — a merge cap, or another station's share of the item — and a chain
     * for more than anybody is waiting for would hand a machine ingredients for items nobody asked for. Re-walking is
     * free of new observations: it uses the same input, whose budget answers out of the snapshot the click was decided
     * from, and fewer runs of the ordered item can never need more ingredients or more steps than the plan that already
     * fitted. A smaller plan that unexpectedly does not hold leaves the whole production part unstarted and refunded,
     * never half of it.
     */
    private @Nullable ProductionPlan<ItemKey, RackPosition> planFor(ProductionPlanInput<ItemKey, RackPosition> input,
            ItemKey key, long needed, ProductionPlan<ItemKey, RackPosition> offered) {
        if (needed >= offered.rootPromise())
            return offered;
        return planProduction(input, key, needed).flatMap(ProductionPlanResult::plan).orElse(null);
    }

    /** An availability that answers 0 for every key: for a request that cannot spend an ingredient at all. */
    private static final ToLongFunction<ItemKey> NOTHING_AVAILABLE = key -> 0L;

    /**
     * The refusal for a click nothing of {@code key} could be promised for: the coarse reason a station's goggles
     * remember, plus the <b>plan refusal and the item it is about</b> when it was a chain that could not be planned
     * (M20, ADR-032).
     * <p>
     * That precise part is the point of the feature: before M20 ordering a chest with no planks answered "not in stock"
     * about the chest, and now the same click can answer {@code MISSING_INGREDIENT} about three oak logs.
     *
     * @param planned  what the planner answered, or {@code null} when nothing was to be produced at all
     * @param planBusy whether a chain was possible but this port already has one open (decision 3)
     */
    private RequestResult nothingAvailable(ItemKey key, List<AislePattern> patterns, StockAccess access,
            @Nullable ProductionPlanResult<ItemKey, RackPosition> planned, boolean planBusy) {
        PlanRefusal refusal = planned == null ? null : planned.refusal().orElse(null);
        RequestRejection reason = nothingAvailableReason(key, patterns, access, refusal, planBusy);
        if (refusal == null)
            return RequestResult.rejected(reason);
        return RequestResult.rejected(reason, refusal, planned.about().orElse(key));
    }

    /**
     * Why nothing of {@code key} could be promised. A stock rule's reserve ({@link RequestRejection#RESERVED}), a
     * stopped item ({@link RequestRejection#PRODUCTION_PAUSED}) and a full production order queue
     * ({@link RequestRejection#PRODUCTION_BUSY}) are told apart from a plain "not in stock", because the cure is a
     * different one in each case: the items may all be there, and what the player has to do is lower a reserve, look at
     * a machine or wait for an order rather than go looking for an item the warehouse is not missing.
     * <p>
     * The reserve answers for both ways it can refuse automation: the requested item is in the racks and held back, or
     * the item could be <b>made</b> and it is the ingredients that are held back.
     */
    private RequestRejection nothingAvailableReason(ItemKey key, List<AislePattern> patterns, StockAccess access,
            @Nullable PlanRefusal refusal, boolean planBusy) {
        // The safety stop comes first and for everyone: waiting does not help and no reserve is in the way — somebody
        // has to look at a machine (ADR-027, extended by ADR-032).
        if (refusal == PlanRefusal.PAUSED)
            return RequestRejection.PRODUCTION_PAUSED;
        // A reserve is checked next and only for the warehouse's own automation: the items are there, they are just
        // not for it (M15). A player is never held back, so they can never see this reason.
        if (access == StockAccess.AUTOMATION && availableStock(key) > 0 && availableTo(access, key) == 0)
            return RequestRejection.RESERVED;
        // Package mode (issue #40): the item would have been made, but nothing is made in package mode. Said instead of
        // "not in stock", because the cure is a different one: the server setting, not a missing item.
        if (packageModeWouldMake(key))
            return RequestRejection.PACKAGE_MODE;
        if (access == StockAccess.AUTOMATION) {
            // The same answer when it is the ingredients that are reserved: without a reserve this aisle could make
            // the item, so "not in stock" would send a player looking for something the warehouse is not missing.
            if (producibleAmount(key, patterns, availabilityLookup()) > 0)
                return RequestRejection.RESERVED;
        }
        // A chain that could not be created because the orders it needs do not exist yet — no free slots, or a port
        // that already has one plan open — is the same answer as a full order queue: wait, or give one up. A chain that
        // is longer or costlier than the configuration allows is <b>not</b> this: waiting would not help, so it keeps
        // the plain "not in stock" until the precise reason reaches the player's own screen.
        if (planBusy || refusal == PlanRefusal.ORDERS_BUSY)
            return RequestRejection.PRODUCTION_BUSY;
        if (!productionOrders.isFull())
            return RequestRejection.NOT_IN_STOCK;
        for (AislePattern candidate : patterns) {
            if (candidate.pattern().produces(key))
                return RequestRejection.PRODUCTION_BUSY;
        }
        return RequestRejection.NOT_IN_STOCK;
    }

    /**
     * Whether package mode is what keeps {@code key} from being made: the mode is on and a pattern of this aisle's
     * stations makes it. Read only when a request is refused, so the walk over the stations costs nothing while the
     * warehouse can serve.
     */
    public boolean packageModeWouldMake(ItemKey key) {
        if (!PackageModeGate.enabled())
            return false;
        for (AislePattern candidate : stationPatterns()) {
            if (candidate.pattern().produces(key))
                return true;
        }
        return false;
    }

    /**
     * Whether a retrieval request may name {@code pos} as its destination: a loaded, aligned {@link LocationKind#OUTPUT}
     * member of this warehouse — a warehouse terminal, or a warehouse port that <b>requests</b> (M27, issue #18,
     * ADR-065). An accepting port must never receive items somebody asked for, and a collecting port takes no delivery
     * at all ({@code TransferContexts}' collect context refuses every insert), so a request to either would be served into
     * an export stream or never be served. The direction is read from the block entity itself, never from the
     * {@link AislePorts} cache, where "not read yet" means the default. One block entity lookup, the same as before the
     * direction was asked.
     * <p>
     * Public since the terminal half of M27: it is the first fact of a package door ({@code PackageDoors}), so the door
     * check of a click and the controller's own check of the request it then makes are the same rule. An unloaded
     * position is never a destination here and is refused before any block entity is asked for, so a caller cannot
     * load a chunk through it. False on a client, without a warehouse and for a removed controller.
     */
    public boolean isRequestDestination(BlockPos pos) {
        WarehouseLayout current = layout;
        if (pos == null || current == null || level == null || level.isClientSide || isRemoved())
            return false;
        return isRequestDestination(current, pos);
    }

    /**
     * Server: the package doors of this warehouse as its terminals' screens list them (M27, issue #18, ADR-065 D9).
     * Built only when a screen's push asks, at most once per {@value DoorDirectory#MAX_AGE_TICKS} ticks plus once per
     * change a hook reports; never saved.
     */
    public DoorDirectory doorDirectory() {
        return doors;
    }

    /** {@link #isRequestDestination(BlockPos)} against a given layout: one block entity lookup. */
    private boolean isRequestDestination(WarehouseLayout current, BlockPos pos) {
        Optional<RackPosition> rack = resolveRack(current, pos);
        if (rack.isEmpty() || !level.isLoaded(pos))
            return false;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof WarehouseMember member) || blockEntity.isRemoved()
                || member.locationKind() != LocationKind.OUTPUT
                || !member.isAlignedWith(current.branch(rack.get().branch()), rack.get().side()))
            return false;
        return !(blockEntity instanceof WarehouseOutputBlockEntity port)
                || port.portDirection() == PortDirection.REQUEST;
    }

    /**
     * Cancels the requests whose destination is no aligned output of this aisle any more although it is loaded (e.g. an
     * output removed before the controller ticked, so it never became a record), or lies outside the aisle. Requests for
     * unloaded destinations are kept. One block entity lookup per distinct destination.
     * <p>
     * A port that is loaded and no longer requests loses its requests here too ({@link #isRequestDestination}, M27,
     * ADR-065). A wrench or a data command reaches {@link #onPortChanged} at once, but a port turned while this
     * controller was not loaded, or an old save, can only be caught by this pass, which runs on every relink and every
     * membership pass.
     *
     * @return whether a request was cancelled
     */
    private boolean pruneRequests(WarehouseLayout current) {
        if (requests.isEmpty())
            return false;
        boolean cancelled = false;
        Set<BlockPos> checked = new HashSet<>();
        for (RetrievalRequest<ItemKey, BlockPos> request : requests.requests()) {
            BlockPos destination = request.destination();
            if (!checked.add(destination))
                continue;
            boolean outside = !current.isRackPosition(destination);
            if (outside || (level.isLoaded(destination) && !isRequestDestination(current, destination)))
                cancelled |= cancelRequestsFor(destination);
        }
        if (cancelled)
            markChunkKeepDirty(); // M19: what the aisle has to do changed
        return cancelled;
    }

    /** Cancels every request for {@code destination} and a crane job serving one of them. */
    private boolean cancelRequestsFor(BlockPos destination) {
        List<RetrievalRequest<ItemKey, BlockPos>> cancelled = requests.cancelFor(destination);
        onRequestsGone(cancelled);
        return !cancelled.isEmpty();
    }

    /**
     * Stock of {@code key} that a new request may still claim ({@code ReservationView#availableStock}): the indexed count
     * minus stock reserved for jobs that serve no request, minus what the open requests for {@code key} still need from
     * storage (their remaining amounts without the items already in the crane's head for them). Reservations backing a
     * request are inside its remaining amount and are not subtracted twice. Never negative.
     * <p>
     * <b>Items a Warehouse Optimizer is moving are added back</b> (issue #46, ADR-079): a relocation reserves its stock
     * at the source before the pick and carries it outside the index after it, and neither may make a player's request
     * see less than the warehouse holds. Such a request is planned from other sources, or waits one trip until the items
     * land.
     */
    public long availableStock(ItemKey key) {
        Objects.requireNonNull(key, "key");
        // Open production orders promise their ingredients exactly as open requests promise their items: both are
        // already spoken for, so neither may be handed out twice (§3.5, ADR-024).
        return dispatch.reservations().availableStock(key,
                RelocationStock.counted(stock.count(key), dispatch.relocatingInFlight(key)),
                requests.remainingOf(key) + fillLedger().owedEmpties(key) + productionOrders.outstandingIngredient(key));
    }

    /**
     * What the warehouse holds of {@code key}: the indexed count plus what a Warehouse Optimizer's crane carries of it
     * right now (issue #46, ADR-079), which is out of the index until the drop. What decides whether a terminal still
     * offers the item and accepts a request for it, so a tidy-up never makes an item vanish from the screen.
     */
    public long heldCount(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return stock.count(key) + dispatch.relocationsByKey().getOrDefault(key, RelocationStock.Moving.NONE).carried();
    }

    /**
     * The storage priority a retrieval of {@code key} reads first (issue #47, ADR-078): the lowest priority among the
     * locations that hold it, {@link AisleFilters#NO_PRIORITY} for a key the index does not hold. A package-mode
     * terminal picks the boxes of an address in this order (issue #40, {@code core.terminal.PackagePick}); one lookup
     * per location of the key.
     */
    public int retrievalPriority(ItemKey key) {
        Objects.requireNonNull(key, "key");
        int lowest = Integer.MAX_VALUE;
        for (LocationCount<RackPosition> at : stock.locationsOf(key))
            lowest = Math.min(lowest, storePriorityAt(at.location()));
        return lowest == Integer.MAX_VALUE ? AisleFilters.NO_PRIORITY : lowest;
    }

    /**
     * What the Warehouse Optimizer's trips are moving right now, per item (issue #46, ADR-079): for a caller that lists
     * every item at once (a terminal's stock snapshot), so the relocated items are counted back in with one walk over
     * the cranes' jobs rather than one per item. Empty while nothing is relocated.
     */
    public Map<ItemKey, RelocationStock.Moving> relocationsMoving() {
        return dispatch.relocationsByKey();
    }

    // --- warehouse optimizer (issue #46, ADR-079) ---------------------------------------------------------------------

    /**
     * Starts a fresh order for the Warehouse Optimizer at {@code optimizer}: move {@code keys} (each once, in order, at
     * most {@code OptimizerLimits#MAX_ROWS}) up to better storage locations, at most {@code optimizer.tripsPerRequest}
     * trips. It replaces whatever order that optimizer had; a trip of the old one under way is finished all the same.
     * Nothing is checked against the stock here: an item with nothing that may move, or nowhere better to go, simply
     * ends at the next dispatch.
     * <p>
     * Only an optimizer this warehouse records as a member may start one: removing a member is what forgets its order
     * ({@code processMembership}), and a misaligned block never becomes one, so an order it started would outlive the
     * block with nobody left to cancel it.
     *
     * @return what happened, or empty when {@code optimizer} is no Warehouse Optimizer member of this warehouse (server
     *         only)
     */
    public Optional<OptimizerOrders.Start> startOptimizerOrder(BlockPos optimizer, List<ItemKey> keys) {
        return startOptimizerOrder(optimizer, keys, OptimizerOrder.Mode.OPTIMISE);
    }

    /**
     * {@link #startOptimizerOrder(BlockPos, List)} for an order in {@code mode}: {@link OptimizerOrder.Mode#MERGE}
     * gathers each item into its home place and empties the places it was spread over (issue #57, ADR-088), at most the
     * same {@code optimizerTripsPerRequest} trips.
     */
    public Optional<OptimizerOrders.Start> startOptimizerOrder(BlockPos optimizer, List<ItemKey> keys,
            OptimizerOrder.Mode mode) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(optimizer, "optimizer");
        Objects.requireNonNull(keys, "keys");
        if (level == null || level.isClientSide)
            return Optional.empty();
        Optional<RackPosition> rack = rackAt(optimizer);
        if (rack.isEmpty() || membership.kindAt(rack.get()).orElse(null) != LocationKind.OPTIMIZER)
            return Optional.empty();
        OptimizerOrders.Start started = optimizerOrders.start(rack.get(), keys,
                WareworksConfig.optimizerTripsPerRequest(), mode);
        if (started == OptimizerOrders.Start.STARTED) {
            setChanged();
            // Event driven like every other new work: the next dispatch plans it, nothing polls (M19).
            markChunkKeepDirty();
        }
        return Optional.of(started);
    }

    /**
     * Cancels the running order of the optimizer at {@code optimizer}: no further trip is planned for it, and a trip
     * under way is finished and still counted.
     *
     * @return whether a running order was cancelled
     */
    public boolean cancelOptimizerOrder(BlockPos optimizer) {
        Optional<RackPosition> rack = rackAt(Objects.requireNonNull(optimizer, "optimizer"));
        if (rack.isEmpty() || !optimizerOrders.cancel(rack.get()))
            return false;
        setChanged();
        return true;
    }

    /**
     * Forgets the order of the optimizer at {@code optimizer}, running or finished: the optimizer was removed. A trip
     * under way is finished all the same.
     *
     * @return whether there was one
     */
    public boolean removeOptimizerOrder(BlockPos optimizer) {
        Optional<RackPosition> rack = rackAt(Objects.requireNonNull(optimizer, "optimizer"));
        if (rack.isEmpty() || !optimizerOrders.remove(rack.get()))
            return false;
        setChanged();
        return true;
    }

    /**
     * The order of the optimizer at {@code optimizer}, running or finished (server): its state, its entries with what
     * each moved, its trips left and the trips on their way. Empty when it has none, or is no rack position here.
     */
    public Optional<OptimizerOrder<ItemKey, RackPosition>> optimizerOrder(BlockPos optimizer) {
        return rackAt(Objects.requireNonNull(optimizer, "optimizer")).flatMap(optimizerOrders::get);
    }

    /**
     * How many items of {@code key} a Warehouse Optimizer may still move (issue #46, ADR-079): the free surplus only.
     * <p>
     * {@link #availableStock} already leaves out what open requests, owed fill containers and production ingredients
     * need; the relocations on their way are taken off again (that figure adds them back), and a stock rule's reserve
     * is held back as from any automation ({@link StockAccess#AUTOMATION}, the stricter of the two). Each source still
     * gives at most what no job has reserved there, which the planner checks location by location.
     * <p>
     * This bound is only half of "reserved stock is left alone": an item moved up still counts, so after every trip the
     * bound is as large as before. The other half is {@link #optimizerHeldBack}, the spoken-for items the planner and
     * the view leave in the worst places.
     */
    public long optimizerMovable(ItemKey key) {
        Objects.requireNonNull(key, "key");
        long free = RelocationStock.free(availableStock(key), dispatch.relocatingInFlight(key));
        return Math.max(0L, stockRules().availableTo(StockAccess.AUTOMATION, key, free));
    }

    /**
     * How many of the indexed items of {@code key} that no job has reserved at their location are spoken for all the
     * same, given that {@code movable} of them may move ({@link #optimizerMovable}): the open requests, owed
     * containers, production ingredients and a reserve, as far as no job carries them yet. They stay where they lie,
     * in the worst places ({@code PlannerInput.RelocateNeed#heldBack}). A bound alone would not do it: an item moved
     * up still counts, so after every trip the free surplus is as large as before, and the order would carry the
     * spoken-for items up as well, one trip after the other.
     */
    private long optimizerHeldBack(ItemKey key, long movable) {
        return Math.max(0L, stock.count(key) - dispatch.reservations().reservedStock(key) - movable);
    }

    /**
     * How many of {@code key} a merge may move (issue #57, ADR-088): the free surplus <b>without</b> taking off the
     * relocations already on their way. A merge trip empties a source toward its home and moves nothing up, so a trip of
     * the order that is still carrying must not make the next source look spoken for (several cranes).
     */
    private long optimizerMergeMovable(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return Math.max(0L, stockRules().availableTo(StockAccess.AUTOMATION, key, availableStock(key)));
    }

    /** What a merge holds back ({@link #optimizerHeldBack}), measured against {@link #optimizerMergeMovable}. */
    private long optimizerMergeHeldBack(ItemKey key, long movable) {
        return Math.max(0L, stock.count(key) - dispatch.reservations().reservedStock(key) - movable);
    }

    /**
     * {@code holdings} with {@code heldBack} items taken off their free figures, the worst place first — the order in
     * which {@link PriorityBreakdown} fills and the planner's relocation stage takes — so the view offers no item the
     * planner would leave where it lies.
     */
    private static List<PriorityBreakdown.Holding> withoutHeldBack(List<PriorityBreakdown.Holding> holdings,
            long heldBack) {
        if (heldBack <= 0)
            return holdings;
        List<PriorityBreakdown.Holding> worstFirst = new ArrayList<>(holdings);
        worstFirst.sort(Comparator.comparingInt(PriorityBreakdown.Holding::priority)
                .thenComparing(PriorityBreakdown.Holding::filterRank, Comparator.reverseOrder()));
        List<PriorityBreakdown.Holding> kept = new ArrayList<>(worstFirst.size());
        long held = heldBack;
        for (PriorityBreakdown.Holding holding : worstFirst) {
            long off = Math.min(held, holding.free());
            held -= off;
            kept.add(new PriorityBreakdown.Holding(holding.priority(), holding.filterRank(), holding.count(),
                    holding.free() - off));
        }
        return kept;
    }

    /**
     * What a Warehouse Optimizer's screen shows for {@code keys} (issue #46, ADR-079), one breakdown per key in their
     * order: the counts per storage priority, what the unloaded locations hold, and how many could move to a better
     * place now. The whole of it — {@link #optimizerRooms} and the counts — in one call.
     * <p>
     * Asked only while a player has the optimizer's screen open, never by a tick: a screen that is looked at for a while
     * keeps its rooms and asks {@link #optimizerView(List, Map)} for the counts alone ({@code OptimizerMenu}).
     */
    public List<PriorityBreakdown> optimizerView(List<ItemKey> keys) {
        return optimizerView(keys, optimizerRooms(keys));
    }

    /**
     * In how many places the warehouse holds each of {@code keys} (issue #57, ADR-088): the index's holders, a place in
     * an unloaded chunk included, a shared inventory counted once (its aliases hold nothing of their own), and a fluid
     * bay left out, which a merge never touches. One index lookup per key and one membership read per holder; shown
     * beside the counts, so the split is visible before a player presses Merge.
     */
    public List<Integer> optimizerPlaces(List<ItemKey> keys) {
        Objects.requireNonNull(keys, "keys");
        List<Integer> places = new ArrayList<>(keys.size());
        for (ItemKey key : keys) {
            int count = 0;
            for (LocationCount<RackPosition> held : stock.locationsOf(key)) {
                RackPosition rack = held.location();
                if (held.count() > 0 && !sharedInventories.isAlias(rack) && !takesFluidContainers(rack))
                    count++;
            }
            places.add(count);
        }
        return places;
    }

    /**
     * The counts half of {@link #optimizerView(List)}: for each key the loaded storage locations that hold it, by
     * priority, and the free surplus of each, measured against {@code rooms} as an earlier {@link #optimizerRooms}
     * found them. A key {@code rooms} does not know has nowhere to go.
     * <p>
     * A location whose chunk is not loaded is counted apart, because a location nobody can read reports no priority,
     * and reading it as priority 0 would show stock where the player put none. A location that reads another one's
     * inventory holds no counts of its own ({@link #sharedInventoryOf}). One index lookup per key and one map lookup per
     * location that holds it; no world access but {@code isLoaded}.
     */
    public List<PriorityBreakdown> optimizerView(List<ItemKey> keys, Map<ItemKey, List<PriorityBreakdown.Room>> rooms) {
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(rooms, "rooms");
        List<PriorityBreakdown> views = new ArrayList<>(keys.size());
        ReservationView<ItemKey, RackPosition> reserved = dispatch.reservations();
        for (ItemKey key : keys) {
            List<PriorityBreakdown.Holding> holdings = new ArrayList<>();
            long unloaded = 0;
            for (LocationCount<RackPosition> held : stock.locationsOf(key)) {
                RackPosition rack = held.location();
                if (sharedInventories.isAlias(rack))
                    continue;
                if (!isStorageLoaded(rack)) {
                    unloaded += held.count();
                    continue;
                }
                holdings.add(new PriorityBreakdown.Holding(storePriorityAt(rack),
                        storeFilterMatch(rack, key).storeRank(), held.count(),
                        held.count() - reserved.reservedStock(rack, key)));
            }
            long movable = optimizerMovable(key);
            views.add(PriorityBreakdown.of(withoutHeldBack(holdings, optimizerHeldBack(key, movable)), unloaded,
                    rooms.getOrDefault(key, List.of()), movable));
        }
        return views;
    }

    /**
     * The rooms half of {@link #optimizerView(List)}: for each key, every loaded storage location that could take more
     * of it — by the same rule the planner's relocation stage uses (issue #46, ADR-079): its filter allows the key, it
     * is no fluid bay, and its snapshot estimate is above what jobs already bring there. Whether it is <b>better</b> than
     * where the key lies is left to {@link PriorityBreakdown#of}, which knows the sources.
     * <p>
     * One walk over the storage locations for all keys together, from the index snapshots and with no live call: an
     * upper bound like the planner's own estimate. A location without a snapshot answers
     * {@link PriorityBreakdown#UNKNOWN_ROOM}, which the screen shows as "?" and never adds. The one walk of the
     * optimizer that grows with the warehouse, so its screen runs it at most every
     * {@code OptimizerMenu#ROOM_INTERVAL_TICKS} and when its rows change.
     */
    public Map<ItemKey, List<PriorityBreakdown.Room>> optimizerRooms(List<ItemKey> keys) {
        Objects.requireNonNull(keys, "keys");
        Map<ItemKey, List<PriorityBreakdown.Room>> rooms = new LinkedHashMap<>();
        for (ItemKey key : keys)
            rooms.put(key, new ArrayList<>());
        if (rooms.isEmpty() || level == null || layout == null)
            return rooms;
        JobPlanner.InsertEstimate<ItemKey, RackPosition> estimate =
                JobPlanner.InsertEstimate.fromSnapshots(stock.readOnlyView(), ItemKey::getMaxStackSize);
        ReservationView<ItemKey, RackPosition> reserved = dispatch.reservations();
        for (LocationRecord record : membership.records(LocationKind.STORAGE)) {
            RackPosition rack = record.position();
            // Never a target, whatever the snapshot says: an alias is counted by another location, and a fluid bay would
            // drain a filled container (ADR-079).
            if (sharedInventories.isAlias(rack) || takesFluidContainers(rack) || !isStorageLoaded(rack))
                continue;
            int priority = storePriorityAt(rack);
            long alreadyComing = reserved.reservedCapacity(rack);
            for (Map.Entry<ItemKey, List<PriorityBreakdown.Room>> entry : rooms.entrySet()) {
                FilterMatch filter = storeFilterMatch(rack, entry.getKey());
                if (!filter.allowsStoring())
                    continue;
                long insertable = estimate.estimateInsertable(rack, entry.getKey());
                if (insertable == JobPlanner.UNKNOWN_CAPACITY) {
                    entry.getValue().add(new PriorityBreakdown.Room(priority, filter.storeRank(),
                            PriorityBreakdown.UNKNOWN_ROOM));
                    continue;
                }
                long room = insertable - alreadyComing;
                if (room > 0)
                    entry.getValue().add(new PriorityBreakdown.Room(priority, filter.storeRank(), room));
            }
        }
        return rooms;
    }

    /**
     * Whether the storage location at {@code rack} and the inventory behind it are in loaded chunks: the dispatch's own
     * test ({@code CraneDispatch#isLoaded}), without which {@link #storePriorityAt} could not be trusted.
     */
    private boolean isStorageLoaded(RackPosition rack) {
        if (level == null || layout == null)
            return false;
        BlockPos pos = layout.rackPos(rack);
        return level.isLoaded(pos) && level.isLoaded(pos.relative(layout.sideDirection(rack)));
    }

    /** Whether an optimizer order still runs, so the dispatch has relocations to plan: one boolean, no world access. */
    boolean hasPendingRelocation() {
        return optimizerOrders.hasPending();
    }

    /**
     * The planner's relocation needs: one per item the running orders list, oldest order first, with what may move of it
     * ({@link #optimizerMovable}). An item with nothing left to move ends here, in every order that lists it, which is
     * one of the two ways an entry ends (the other is the planner finding nowhere better, {@link #onRelocationsExhausted}).
     */
    List<PlannerInput.RelocateNeed<ItemKey>> relocationNeeds() {
        if (!optimizerOrders.hasPending())
            return List.of();
        List<PlannerInput.RelocateNeed<ItemKey>> needs = new ArrayList<>();
        boolean changed = false;
        for (OptimizerOrders.OpenEntry<ItemKey> entry : optimizerOrders.openEntries()) {
            boolean merge = entry.mode() == OptimizerOrder.Mode.MERGE;
            long movable = merge ? optimizerMergeMovable(entry.key()) : optimizerMovable(entry.key());
            // Nothing of it may move at all, which the controller knows before the planner is asked (issue #53): none
            // in stock is the one case a row still reads "Nothing to move"; otherwise all of it is spoken for.
            if (movable <= 0)
                changed |= optimizerOrders.endKey(entry.key(), stock.count(entry.key()) <= 0
                        ? RelocationReason.NONE_IN_STOCK : RelocationReason.SPOKEN_FOR);
            else
                needs.add(new PlannerInput.RelocateNeed<>(entry.id(), entry.key(), movable,
                        merge ? optimizerMergeHeldBack(entry.key(), movable) : optimizerHeldBack(entry.key(), movable),
                        merge));
        }
        if (changed)
            setChanged();
        return needs;
    }

    /**
     * The planner found nowhere better for the items of these entries, during a run in which no other crane held a job
     * (a busy crane blocks the reach of the others, so "nothing found" would not mean "nothing fits" then): the items end
     * in every order that lists them.
     */
    void onRelocationsExhausted(Map<UUID, RelocationReason> entries) {
        if (optimizerOrders.endExhausted(entries))
            setChanged();
    }

    /** A crane took the relocation {@code job}: one trip of the order it serves is spent. */
    void onRelocationAssigned(TransportJob<ItemKey, RackPosition> job) {
        if (job.type() == JobType.RELOCATE && optimizerOrders.onAssigned(job.id(), job.key()))
            setChanged();
    }

    /**
     * Forgets the optimizer trips no crane of the warehouse holds any more, {@code liveJobs} being every job the dispatch
     * tracks: a crane broken or cleared while its report could not reach this controller. Nothing to do, and nothing
     * read, while no order remembers a trip.
     */
    void retainOptimizerTrips(Set<UUID> liveJobs) {
        if (optimizerOrders.hasTripsInFlight() && optimizerOrders.retainTrips(liveJobs))
            setChanged();
    }

    /** A relocation trip is over, finished, given up or lost: its order stops remembering it. */
    private void onRelocationEnded(TransportJob<ItemKey, RackPosition> job) {
        if (job.type() == JobType.RELOCATE && optimizerOrders.onJobEnded(job.id()))
            setChanged();
    }

    // --- fill requests (M31, issue #21, ADR-073) ----------------------------------------------------------------------

    /**
     * Where a fill trip goes once its containers are filled: the station of its open fill request, that station's kind
     * and the filled key the request asked for.
     *
     * @param station  the station's rack position
     * @param kind     its kind, an {@link LocationKind#OUTPUT}, or the {@link LocationKind#PRODUCTION} station of a fluid
     *                 line (issue #55, ADR-089)
     * @param expected the filled container the request asked for, which the fill must hand back exactly
     */
    public record FillDestination(RackPosition station, LocationKind kind, ItemKey expected) {
        public FillDestination {
            Objects.requireNonNull(station, "station");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(expected, "expected");
        }
    }

    /**
     * Server: where {@code job}, a fill trip at its bay, goes once its containers are filled ({@code
     * CraneExecution#performFill}): the station of its open fill request and the key that request asked for — or empty
     * when nobody is waiting any more (the request is gone, it is no fill request, its station is no output of this
     * warehouse, or the containers the job carries are not what that key is filled from). An empty answer means "do not
     * fill": the empties are rerouted onto a shelf.
     */
    public Optional<FillDestination> fillDestination(TransportJob<ItemKey, RackPosition> job) {
        Objects.requireNonNull(job, "job");
        if (level == null || level.isClientSide || layout == null || job.type() != JobType.FILL)
            return Optional.empty();
        // A fluid line of a production order (issue #55, ADR-089): the same fill trip, whose request id is the line. A
        // line that is no longer open, or whose container is not what the job carries, answers "nobody waits": the empties
        // are then rerouted onto a shelf, never filled for nobody.
        if (job.requestId().filter(id -> productionOrders.byLine(id).isPresent()).isPresent())
            return fluidLineDestination(job);
        Optional<RetrievalRequest<ItemKey, BlockPos>> request = job.requestId().flatMap(requests::get);
        if (request.isEmpty() || !request.get().isFill())
            return Optional.empty();
        Optional<FillLedger.Recipe<ItemKey, FluidKey>> recipe = fillRecipes.of(request.get().key());
        if (recipe.isEmpty() || !recipe.get().emptyKey().equals(job.key()))
            return Optional.empty();
        return rackOf(request.get().destination())
                .filter(rack -> kindAt(rack).orElse(null) == LocationKind.OUTPUT)
                .map(rack -> new FillDestination(rack, LocationKind.OUTPUT, request.get().key()));
    }

    /** {@link #fillDestination} of a fill trip serving a fluid line: its open order's production station. */
    private Optional<FillDestination> fluidLineDestination(TransportJob<ItemKey, RackPosition> job) {
        UUID lineId = job.requestId().orElseThrow();
        Optional<ProductionOrder<ItemKey, RackPosition>> order = productionOrders.byLine(lineId)
                .filter(ProductionOrder::isOpen);
        Optional<SupplyLine<ItemKey>> line = order.flatMap(found -> found.line(lineId))
                .filter(found -> found.isFluid() && !found.isTank() && !found.isComplete());
        if (line.isEmpty() || membership.kindAt(order.get().station()).orElse(null) != LocationKind.PRODUCTION)
            return Optional.empty();
        Optional<FillLedger.Recipe<ItemKey, FluidKey>> recipe = fillRecipes.of(line.get().key());
        if (recipe.isEmpty() || !recipe.get().emptyKey().equals(job.key()))
            return Optional.empty();
        return Optional.of(new FillDestination(order.get().station(), LocationKind.PRODUCTION, line.get().key()));
    }

    /**
     * Filled containers of this aisle's open fluid lines that stand in the buffer of production station {@code station}
     * right now (issue #55, ADR-089): delivered, and not yet taken by the player's machine. They count against the two
     * containers a station may have in flight ({@link PlannerInput.FillSupply#MAX_AT_STATION}). One buffer read of a
     * loaded station; 0 for any other.
     */
    public int fluidContainersHeldAt(RackPosition station) {
        Objects.requireNonNull(station, "station");
        if (level == null || layout == null)
            return 0;
        Set<ItemKey> keys = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.ordersFor(station)) {
            if (!order.isOpen())
                continue;
            for (SupplyLine<ItemKey> line : order.lines()) {
                if (line.isFluid() && !line.isTank()) // a tank line puts no container into the buffer (issue #70)
                    keys.add(line.key());
            }
        }
        if (keys.isEmpty())
            return 0;
        return productionStationAt(station).map(found -> (int) Math.min(Integer.MAX_VALUE, found.countOf(keys)))
                .orElse(0);
    }

    /** The ids of every open fluid line of the orders at production station {@code station} (issue #55 review). */
    public List<UUID> openFluidLinesAt(RackPosition station) {
        Objects.requireNonNull(station, "station");
        List<UUID> ids = new ArrayList<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.ordersFor(station)) {
            if (!order.isOpen())
                continue;
            for (SupplyLine<ItemKey> line : order.lines()) {
                if (line.isFluid() && !line.isTank() && !line.isComplete())
                    ids.add(line.id());
            }
        }
        return ids;
    }

    /**
     * The recipe of a filled container key (M31): its empty container, fluid and millibuckets, or empty when it cannot
     * be filled from an empty container of its own.
     */
    public Optional<FillLedger.Recipe<ItemKey, FluidKey>> fillRecipe(ItemKey filledKey) {
        return fillRecipes.of(Objects.requireNonNull(filledKey, "filledKey"));
    }

    /**
     * What the open fill requests have promised right now (M31, D5): empty containers out of the racks, fluid out of
     * the bays and the fluid planned trips will take out of each bay. Rebuilt per question from the request queue and
     * the job the dispatch tracks, never saved; a warehouse without fill requests answers {@link FillLedger#empty()}
     * after one pass over the queue.
     */
    public FillLedger<ItemKey, FluidKey, RackPosition> fillLedger() {
        List<RetrievalRequest<ItemKey, BlockPos>> fills = requests.requestsOf(RequestKind.FILL);
        // The open fluid lines of production orders owe containers exactly as a fill request does (issue #55, ADR-089):
        // each one is entered as a synthetic fill request with the line's id, so the empties and the fluid they will take
        // are owed to them and no terminal fill or second order is promised the same ones. In memory only, rebuilt per
        // question like everything here; an aisle without a fluid line pays one pass over its orders.
        if (layout != null && level != null && !level.isClientSide && productionOrders.hasOpenFluidLine()) {
            List<RetrievalRequest<ItemKey, BlockPos>> all = new ArrayList<>(fills);
            for (PlannerInput.SupplyNeed<ItemKey, RackPosition> need : supplyNeeds()) {
                // A tank line owes no container: its fluid is the pour ledger's (issue #70, ADR-093).
                if (need.fluid() && !need.poured())
                    all.add(new RetrievalRequest<>(need.id(), need.key(), need.remaining(), need.remaining(),
                            layout.rackPos(need.station()), RequestKind.FILL));
            }
            // A chain parent waits for its fluid step and asks for nothing yet (supplyNeeds), but its bucket lines owe
            // their empties and their fluid all the same: the made fluid that lands early, the stock share and the empties
            // the plan counted must not go to a terminal fill or a second chain meanwhile. The pour ledger holds the tank
            // lines of such orders already; this holds the bucket lines.
            for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
                if (order.state() != ProductionOrderState.WAITING_FOR_INGREDIENTS
                        || membership.kindAt(order.station()).orElse(null) != LocationKind.PRODUCTION
                        || !productionOrders.hasOpenChildren(order.id()))
                    continue;
                for (SupplyLine<ItemKey> line : order.lines()) {
                    if (line.isFluid() && !line.isTank() && line.remaining() > 0)
                        all.add(new RetrievalRequest<>(line.id(), line.key(), line.remaining(), line.remaining(),
                                layout.rackPos(order.station()), RequestKind.FILL));
                }
            }
            fills = all;
        }
        if (fills.isEmpty())
            return FillLedger.empty();
        return FillLedger.of(fills, dispatch.trackedJobs(), fillRecipes::of);
    }

    /**
     * Millibuckets of {@code fluid} a new fill request may still claim: what the bays hold minus what the open fill
     * requests still need (M31, D5). Never negative.
     */
    public long availableFluid(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        // The open tank lines owe their fluid as well (issue #70, ADR-093): less what the cranes' tanks already hold.
        return Math.max(0L, fluidStock.count(fluid) - fillLedger().owedFluid(fluid) - pourLedger().owedFluid(fluid));
    }

    // --- crane tanks (issue #70, ADR-093) ----------------------------------------------------------------------------

    /**
     * What the open <b>tank lines</b> and the pour trips have promised right now (issue #70, ADR-093): millibuckets held
     * at a bay for a trip that has not pumped, inbound to a station and still owed by the bays. Rebuilt per question
     * from the open orders and the jobs the dispatch tracks, never saved; an aisle without an open tank line answers an
     * empty ledger after one pass over its orders.
     */
    public PourLedger<ItemKey, FluidKey, RackPosition> pourLedger() {
        boolean tankLines = productionOrders.hasOpenTankLine();
        // A warehouse without production still owes its fluid outputs' pulses (issue #77, ADR-094).
        if (layout == null || level == null || level.isClientSide || !tankLines && membership.fluidOutputs() == 0)
            return PourLedger.of(List.of(), List.of());
        List<PourLedger.Line<ItemKey, FluidKey, RackPosition>> lines = new ArrayList<>();
        if (tankLines) {
            for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
                for (SupplyLine<ItemKey> line : order.lines()) {
                    if (!line.isTank() || line.isComplete())
                        continue;
                    tankFluidOf(line).ifPresent(fluid -> lines.add(new PourLedger.Line<>(line.id(), line.key(), fluid,
                            order.station(), line.remaining())));
                }
            }
        }
        // One line per loaded fluid output that may take its filter fluid, owing only its pending pulses: the stock refill
        // owes nothing. A line of 0 still counts the trips on their way for the output's demand id, refills included.
        for (FluidOutputDemandAt output : loadedFluidOutputs()) {
            if (!output.output().needsReclaim())
                lines.add(new PourLedger.Line<>(output.output().demandId(), output.key(), output.fluid(),
                        output.rack(), output.output().pendingMb()));
        }
        return PourLedger.of(lines, dispatch.trackedJobs());
    }

    // --- fluid outputs (issue #77, ADR-094) -------------------------------------------------------------------------

    /**
     * A loaded fluid output of this aisle (any {@link FluidDemandStation}) with a demand fluid that round-trips through
     * its bucket.
     *
     * @param output the block entity
     * @param rack   its rack position
     * @param fluid  its demand fluid (a fluid output's filter fluid)
     * @param key    that fluid's filled bucket, the key of its crane jobs (ADR-093)
     */
    private record FluidOutputDemandAt(FluidDemandStation output, RackPosition rack, FluidKey fluid, ItemKey key) {
    }

    /** The loaded fluid outputs of this aisle with a usable filter; a walk over the fluid output records only. */
    private List<FluidOutputDemandAt> loadedFluidOutputs() {
        if (membership.fluidOutputs() == 0)
            return List.of();
        List<FluidOutputDemandAt> outputs = new ArrayList<>();
        for (LocationRecord record : fluidOutputStations())
            fluidOutputDemandAt(record.position()).ifPresent(outputs::add);
        return outputs;
    }

    private Optional<FluidOutputDemandAt> fluidOutputDemandAt(RackPosition rack) {
        Optional<FluidDemandStation> output = fluidOutputAt(rack);
        if (output.isEmpty())
            return Optional.empty();
        Optional<FluidKey> fluid = output.get().demandFluid();
        if (fluid.isEmpty())
            return Optional.empty();
        ItemKey key = CraneDispatch.bucketKeyOf(fluid.get());
        return key == null ? Optional.empty()
                : Optional.of(new FluidOutputDemandAt(output.get(), rack, fluid.get(), key));
    }

    /**
     * The loaded block recorded as a fluid output at {@code rack}, if it is one: a fluid output or any other
     * {@link FluidDemandStation} of that kind.
     */
    Optional<FluidDemandStation> fluidOutputAt(RackPosition rack) {
        if (level == null || layout == null || membership.kindAt(rack).orElse(null) != LocationKind.FLUID_OUTPUT
                || !fluidOutputsUnloadedForTest.isEmpty() && fluidOutputsUnloadedForTest.contains(rack))
            return Optional.empty();
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return Optional.empty();
        BlockEntity blockEntity = level.getBlockEntity(pos);
        return blockEntity instanceof FluidDemandStation output && !blockEntity.isRemoved()
                ? Optional.of(output) : Optional.empty();
    }

    /**
     * What the fluid outputs ask the cranes for (issue #77, ADR-094), for the planner after {@link #supplyNeeds}: at most
     * one need per loaded output with a filter and no old fluid to hand back, its id the output's demand id and its key
     * the filter fluid's bucket, on the tank route.
     * <ul>
     * <li>A <b>released need</b> while pulses wait: {@code min(pending, }{@link #fluidAvailableToLine}{@code )}, so a
     * stock keeper's reserve holds back an output exactly as it holds back any other automation.</li>
     * <li>A <b>stock refill</b> while a stock tank is fitted and no pulse waits: {@code min(stock room, what is left of
     * the fluid after everything owed)}. All refills come after all released needs, so they are planned last of all,
     * and they owe nothing in the {@link #pourLedger}.</li>
     * </ul>
     * Both use the demand id, so the trips on their way for it ({@link PourLedger#inFlight}) cover both kinds. Empty
     * without a fluid output; one walk over the fluid output records otherwise.
     */
    public List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> fluidOutputNeeds() {
        if (level == null || level.isClientSide || layout == null || membership.fluidOutputs() == 0)
            return List.of();
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> released = new ArrayList<>();
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> refills = new ArrayList<>();
        FillLedger<ItemKey, FluidKey, RackPosition> fills = null;
        PourLedger<ItemKey, FluidKey, RackPosition> pours = null;
        List<FluidOutputDemandAt> outputs = loadedFluidOutputs();
        for (FluidOutputDemandAt output : outputs) {
            FluidDemandStation station = output.output();
            if (station.needsReclaim())
                continue;
            int pending = station.pendingMb();
            long wanted = pending > 0 ? pending : station.refillMb();
            if (wanted < 1)
                continue;
            if (fills == null) {
                fills = fillLedger();
                pours = pourLedger();
            }
            UUID demand = output.output().demandId();
            // A released need yields only to the outputs ranked before it; a refill yields to every output.
            long laterOwed = pending > 0 ? owedByLaterOutputs(output.fluid(), demand, pours, outputs) : 0L;
            long remaining = Math.min(wanted, fluidAvailableToLine(output.fluid(), demand, fills, pours, laterOwed));
            // A filling station takes whole containers only (ADR-095): less than one is no need at all.
            int portion = Math.max(1, station.portionMb());
            remaining -= remaining % portion;
            if (remaining < 1)
                continue;
            // And one trip comes out of one bay: bays that each hold less than one container are no source.
            if (portion > 1 && largestBayHolding(output.fluid()) < portion)
                continue;
            PlannerInput.SupplyNeed<ItemKey, RackPosition> need = PlannerInput.SupplyNeed.forFluidOutput(demand,
                    output.key(), (int) Math.min(Integer.MAX_VALUE, remaining), output.rack(), portion);
            (pending > 0 ? released : refills).add(need);
        }
        if (refills.isEmpty())
            return List.copyOf(released);
        released.addAll(refills);
        return List.copyOf(released);
    }

    /**
     * Whether a fluid output still has work for a crane (issue #77): one of {@link #fluidOutputNeeds} is not all on its
     * way yet and its output has room for a pour. A need whose trips are all in flight, or whose output is full and never
     * drained, is no work, so such a warehouse idles and backs off like any other.
     */
    public boolean hasFluidOutputWork() {
        List<PlannerInput.SupplyNeed<ItemKey, RackPosition>> needs = fluidOutputNeeds();
        if (needs.isEmpty())
            return false;
        PourLedger<ItemKey, FluidKey, RackPosition> pours = pourLedger();
        for (PlannerInput.SupplyNeed<ItemKey, RackPosition> need : needs) {
            if (need.remaining() - pours.inFlight(need.id()) < need.portionMb())
                continue;
            Optional<FluidOutputDemandAt> output = fluidOutputDemandAt(need.station());
            if (output.isPresent() && fluidOutputRoom(need.station(), output.get().fluid(), pours) >= 1)
                return true;
        }
        return false;
    }

    /**
     * Millibuckets of {@code fluid} pour line {@code lineId} may take out of storage in all (issue #77, ADR-094): the
     * bays' fluid plus what the cranes already hold for this line, less what every <b>other</b> fill and pour line still
     * owes, and then the stock keeper's reserve for {@link StockAccess#AUTOMATION}. The reserve is applied to that net
     * amount before any clamp, so a reserve of 400 over 1000 mB leaves exactly 600 to the line. Never negative.
     * <p>
     * Fluid outputs rank among themselves in {@link #fluidOutputStations()} order: the pulses of an output yield only to
     * the outputs of the same fluid ranked before it, never to those after it, so two outputs that share too little
     * fluid do not both wait for each other (the first is served, the second takes what is left). A stock refill yields
     * to every output.
     */
    public long fluidAvailableToLine(FluidKey fluid, UUID lineId) {
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(lineId, "lineId");
        PourLedger<ItemKey, FluidKey, RackPosition> pours = pourLedger();
        return fluidAvailableToLine(fluid, lineId, fillLedger(), pours,
                owedByLaterOutputs(fluid, lineId, pours, loadedFluidOutputs()));
    }

    /**
     * {@link #fluidAvailableToLine(FluidKey, UUID)} for several fluids at once, with the ledgers built once: what a fluid
     * filling station's screen shows per fluid (ADR-095). Asked by an open screen's push only, never per tick.
     */
    public Map<FluidKey, Long> fluidAvailableToLine(Collection<FluidKey> fluids, UUID lineId) {
        Objects.requireNonNull(fluids, "fluids");
        Objects.requireNonNull(lineId, "lineId");
        if (fluids.isEmpty())
            return Map.of();
        FillLedger<ItemKey, FluidKey, RackPosition> fills = fillLedger();
        PourLedger<ItemKey, FluidKey, RackPosition> pours = pourLedger();
        List<FluidOutputDemandAt> outputs = loadedFluidOutputs();
        Map<FluidKey, Long> available = new HashMap<>();
        for (FluidKey fluid : fluids)
            available.put(fluid, fluidAvailableToLine(fluid, lineId, fills, pours,
                    owedByLaterOutputs(fluid, lineId, pours, outputs)));
        return available;
    }

    /**
     * The most one fluid bay of this warehouse holds of {@code fluid} (ADR-095): a filling station's trip comes out of
     * one bay, so bays that each hold less than one container's need are no source for it, however much they hold
     * together. A walk over the bays holding the fluid only.
     */
    private long largestBayHolding(FluidKey fluid) {
        long largest = 0L;
        for (LocationCount<RackPosition> entry : fluidStock.locationsOf(fluid))
            largest = Math.max(largest, entry.count());
        return largest;
    }

    /**
     * What the outputs of {@code fluid} ranked after output line {@code lineId} still owe (issue #77): their owed fluid
     * does not count against that line. 0 when {@code lineId} is no output among {@code outputs}.
     */
    private static long owedByLaterOutputs(FluidKey fluid, UUID lineId, PourLedger<ItemKey, FluidKey, RackPosition> pours,
            List<FluidOutputDemandAt> outputs) {
        long later = 0L;
        boolean seen = false;
        for (FluidOutputDemandAt output : outputs) {
            if (!seen)
                seen = output.output().demandId().equals(lineId);
            else if (output.fluid().equals(fluid))
                later += pours.owedBy(output.output().demandId());
        }
        return later;
    }

    private long fluidAvailableToLine(FluidKey fluid, UUID lineId, FillLedger<ItemKey, FluidKey, RackPosition> fills,
            PourLedger<ItemKey, FluidKey, RackPosition> pours, long laterOutputsOwed) {
        long net = fluidNetToLine(fluid, lineId, fills, pours, laterOutputsOwed);
        return fluidStockRules().availableTo(StockAccess.AUTOMATION, fluid, Math.max(0L, net));
    }

    /**
     * The fluid line {@code lineId} may count on before the keeper reserve is applied (issue #84, ADR-098 D3): what the
     * bays hold plus what cranes hold for the line, less what every other line is owed (open fill requests, tank lines,
     * the outputs ranked before it). It already contains the line's own trips, planned or pumped. May be negative.
     */
    private long fluidNetToLine(FluidKey fluid, UUID lineId, FillLedger<ItemKey, FluidKey, RackPosition> fills,
            PourLedger<ItemKey, FluidKey, RackPosition> pours, long laterOutputsOwed) {
        long owedByOthers = fills.owedFluid(fluid) + pours.owedFluid(fluid) - pours.owedBy(lineId) - laterOutputsOwed;
        return fluidStock.count(fluid) + pours.heldFor(lineId) - owedByOthers;
    }

    /**
     * Why the pulses of the fluid output at {@code rack} wait for a crane (issue #77, ADR-094), worked out now rather
     * than from a planning run: {@code NO_TANK_CRANE} (no crane of the warehouse has a tank), {@code NOT_IN_STOCK} (the
     * bays hold nothing more it may take) or {@code OUTPUT_FULL} (no room for a pour). Empty while nothing waits or
     * while all of it is on its way. While old fluid must go back first, the reason is the reclaim's, as the last
     * dispatch saw it ({@code WAREHOUSE_FULL}: no bay takes it, or {@code NO_TANK_CRANE}). Never part of
     * {@link #lastPlanReason}.
     */
    public Optional<NoJobReason> outputWaitReason(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        if (level == null || level.isClientSide || layout == null)
            return Optional.empty();
        if (fluidOutputAt(rack).filter(FluidDemandStation::needsReclaim).isPresent())
            return dispatch.fluidStationReason(rack);
        Optional<FluidOutputDemandAt> found = fluidOutputDemandAt(rack);
        if (found.isEmpty())
            return Optional.empty();
        FluidOutputDemandAt output = found.get();
        int pending = output.output().pendingMb();
        if (pending < 1 || output.output().needsReclaim())
            return Optional.empty();
        PourLedger<ItemKey, FluidKey, RackPosition> pours = pourLedger();
        UUID demand = output.output().demandId();
        long inFlight = pours.inFlight(demand);
        if (pending - inFlight < 1)
            return Optional.empty();
        if (!hasTankCrane())
            return Optional.of(NoJobReason.NO_TANK_CRANE);
        long available = fluidAvailableToLine(output.fluid(), demand, fillLedger(), pours,
                owedByLaterOutputs(output.fluid(), demand, pours, loadedFluidOutputs()));
        // Less than one container's need for a filling station (ADR-095) is as good as nothing.
        int portion = Math.max(1, output.output().portionMb());
        if (Math.min(pending, available) - inFlight < portion)
            return Optional.of(NoJobReason.NOT_IN_STOCK);
        if (portion > 1 && largestBayHolding(output.fluid()) < portion)
            return Optional.of(NoJobReason.NOT_IN_STOCK);
        if (output.output().pourRoomMb() - pours.inboundAt(rack, output.fluid()) < 1)
            return Optional.of(NoJobReason.OUTPUT_FULL);
        return Optional.empty();
    }

    /** {@link #outputWaitReason(RackPosition)} for the output at world position {@code pos}. */
    public Optional<NoJobReason> outputWaitReasonAt(BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        if (layout == null)
            return Optional.empty();
        return rackAt(pos).flatMap(this::outputWaitReason);
    }

    /**
     * The room a pour of {@code fluid} finds in the fluid output at {@code rack} (issue #77): its
     * {@link FluidDemandStation#pourRoomMb} less the pours already on their way to it; 0 for another fluid, while old fluid
     * must go back first, or for an output that is not loaded.
     */
    private long fluidOutputRoom(RackPosition rack, FluidKey fluid, PourLedger<ItemKey, FluidKey, RackPosition> pours) {
        Optional<FluidDemandStation> output = fluidOutputAt(rack);
        if (output.isEmpty() || output.get().demandFluid().filter(fluid::equals).isEmpty())
            return 0L;
        if (output.get().needsReclaim())
            return 0L;
        return Math.max(0L, (long) output.get().pourRoomMb() - pours.inboundAt(rack, fluid));
    }

    /** Registers the demand id of every loaded fluid output member; one walk over the fluid output records. */
    private void rebuildFluidDemands() {
        if (level == null || level.isClientSide || membership.fluidOutputs() == 0)
            return;
        for (LocationRecord record : fluidOutputStations())
            fluidOutputAt(record.position()).ifPresent(output -> {
                liveFluidDemands.values().removeIf(record.position()::equals);
                liveFluidDemands.put(output.demandId(), record.position());
            });
    }

    /**
     * The bays a pour's leftover {@code fluid} may be pumped back into (issue #70, ADR-093): every loaded fluid bay of this
     * warehouse that holds the fluid, or is empty and accepts it by its filter, each with the room it takes of it now (the
     * bay's own fill, simulated) less what is already on its way there (issue #72, {@link InboundFluid}): another crane's
     * leftover, or a filled container being stored. An empty bay another fluid is on its way to is left out, because it
     * will hold that fluid when the crane arrives. In storage order; a walk over the storage locations, asked only by a
     * pour reroute and a tank return trip.
     */
    List<PlannerInput.TankBay<RackPosition>> tankReturnBays(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        InboundFluid<FluidKey, RackPosition> inbound = InboundFluid.of(dispatch.jobsOnTheirWay(), key -> FluidContainers
                .contents(key).map(held -> new InboundFluid.Contents<>(held.fluid(), held.millibuckets())));
        List<PlannerInput.TankBay<RackPosition>> bays = new ArrayList<>();
        for (LocationRecord record : storageLocations()) {
            RackPosition rack = record.position();
            if (isStorageAlias(rack) || !takesFluidContainers(rack))
                continue;
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof FluidBayBlockEntity bay)
                    || bay.isRemoved())
                continue;
            long room = inbound.roomFor(rack, bay.millibuckets() <= 0, fluid,
                    bay.fill(fluid.toStack((int) Math.min(Integer.MAX_VALUE, bay.capacity())), true));
            if (room > 0)
                bays.add(new PlannerInput.TankBay<>(rack, room));
        }
        return bays;
    }

    /** The fluid of tank line {@code line}, or empty when its id is no fluid of this game (its mod was removed). */
    private static Optional<FluidKey> tankFluidOf(SupplyLine<ItemKey> line) {
        return line.fluid().flatMap(PatternFluids::resolve).map(FluidKey::of);
    }

    /** Server: whether a loaded crane of this warehouse has a Crane Fluid Tank fitted, powered or not, busy or not. */
    public boolean hasTankCrane() {
        if (level == null || level.isClientSide || layout == null)
            return false;
        for (StackerCraneBlockEntity crane : cranes()) {
            if (crane.hasTank())
                return true;
        }
        return false;
    }

    /**
     * Server: whether a new fluid line of {@code fluid} to production station {@code station} goes by tank (issue #70,
     * ADR-093): a crane with a tank of this warehouse reaches the station and a bay holding the fluid. Whether that crane
     * is turning, overloaded or busy decides when the line is served, never which route it takes. A fluid the bays do not
     * hold yet but a pattern makes goes by tank too ({@link #tankCraneServesMade}, issue #82).
     */
    public boolean tankCraneServes(RackPosition station, FluidKey fluid) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null || !hasTankCrane())
            return false;
        List<RackPosition> bays = new ArrayList<>();
        for (LocationCount<RackPosition> entry : fluidStock.locationsOf(fluid))
            bays.add(entry.location());
        return !bays.isEmpty() && dispatch.tankCraneReaches(level, layout, station, bays);
    }

    /** Millibuckets of {@code fluid} the bays of this warehouse hold, promised or not. */
    long fluidStockOf(FluidKey fluid) {
        return fluidStock.count(Objects.requireNonNull(fluid, "fluid"));
    }

    /**
     * Server: whether a tank crane could pour {@code fluid} into production station {@code station} once a pattern has
     * made it (issue #82, ADR-096): a crane with a tank of this warehouse reaches the station and a bay the made fluid can
     * land in ({@link #tankReturnBays}: one that holds it, or an empty one that accepts it, with room). With no fluid in
     * stock {@link #tankCraneServes} is always false, so without this a line whose fluid is to be made would always go
     * by bucket and need empties the tank does not. The route only asks this while the bays hold none of the fluid
     * ({@link FluidRoute#forNewLine}): stock no tank crane reaches keeps the line a bucket line.
     */
    public boolean tankCraneServesMade(RackPosition station, FluidKey fluid) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null || !hasTankCrane())
            return false;
        List<RackPosition> bays = new ArrayList<>();
        for (PlannerInput.TankBay<RackPosition> bay : tankReturnBays(fluid))
            bays.add(bay.bay());
        return !bays.isEmpty() && dispatch.tankCraneReaches(level, layout, station, bays);
    }

    /**
     * The room a pour of {@code fluid} has at production station {@code station} (issue #70, ADR-093): exactly −1 when no
     * compartment is left for it — both bound to other fluids, or an empty one claimed by a pour of another fluid already
     * on its way ({@code pours}' {@link PourLedger#inboundFluids}) — otherwise the compartment's free room less the pours
     * of this fluid on their way to it, at least 0. 0 for a station that is not loaded.
     */
    public long tankStationRoom(RackPosition station, FluidKey fluid, PourLedger<ItemKey, FluidKey, RackPosition> pours) {
        Objects.requireNonNull(station, "station");
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(pours, "pours");
        if (membership.kindAt(station).orElse(null) == LocationKind.FLUID_OUTPUT)
            return fluidOutputRoom(station, fluid, pours);
        Optional<WarehouseProductionBlockEntity> found = productionStationAt(station);
        if (found.isEmpty())
            return 0L;
        Set<FluidKey> others = new HashSet<>(pours.inboundFluids(station));
        others.remove(fluid);
        long room = found.get().tankRoomFor(fluid, others);
        return room < 0L ? -1L : Math.max(0L, room - pours.inboundAt(station, fluid));
    }

    /**
     * Millibuckets of {@code fluid} in a tank compartment of production station {@code station} that a new tank line may
     * count as delivered (issue #70, ADR-093): what the compartment holds beyond what the open tank lines of that fluid
     * there were delivered. 0 for a station that is not loaded.
     */
    long tankResidue(FluidKey fluid, RackPosition station) {
        Optional<WarehouseProductionBlockEntity> found = productionStationAt(station);
        if (found.isEmpty())
            return 0L;
        long held = found.get().tank().amountOf(fluid);
        return held <= 0L ? 0L : Math.max(0L, held - tankDeliveredAt(station, fluid));
    }

    /** Millibuckets the open tank lines of {@code fluid} at {@code station} were delivered and may still use. */
    private long tankDeliveredAt(RackPosition station, FluidKey fluid) {
        long delivered = 0L;
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.ordersFor(station)) {
            if (!order.isOpen())
                continue;
            for (SupplyLine<ItemKey> line : order.lines()) {
                if (line.isTank() && line.delivered() > 0 && tankFluidOf(line).filter(fluid::equals).isPresent())
                    delivered += line.delivered();
            }
        }
        return delivered;
    }

    /**
     * {@code order} with its tank lines credited with the fluid already standing in its station's compartments (issue
     * #70, ADR-093): {@link TankTrip#residueCredit} of what the compartment holds beyond what the open tank lines of that
     * fluid there were delivered, and beyond what earlier orders of the same plan were credited ({@code credited}, which
     * this call adds to).
     */
    private ProductionOrder<ItemKey, RackPosition> withTankResidue(ProductionOrder<ItemKey, RackPosition> order,
            Map<FluidKey, Long> credited, long now, long timeout) {
        Optional<WarehouseProductionBlockEntity> station = Optional.empty();
        ProductionOrder<ItemKey, RackPosition> result = order;
        for (SupplyLine<ItemKey> line : order.lines()) {
            if (!line.isTank())
                continue;
            Optional<FluidKey> fluid = tankFluidOf(line);
            if (fluid.isEmpty())
                continue;
            if (station.isEmpty())
                station = productionStationAt(order.station());
            if (station.isEmpty())
                return result;
            long compartment = station.get().tank().amountOf(fluid.get());
            if (compartment <= 0L)
                continue;
            long counted = tankDeliveredAt(order.station(), fluid.get()) + credited.getOrDefault(fluid.get(), 0L);
            int credit = TankTrip.residueCredit(compartment, counted, line.required());
            if (credit <= 0)
                continue;
            credited.merge(fluid.get(), (long) credit, Long::sum);
            result = result.withCredited(line.id(), credit, now, timeout);
        }
        return result;
    }

    /**
     * The open fluid orders whose deadline does not run because their made fluid is held back for a reason that is
     * planned, not a fault (issue #82, ADR-096 P6): no crane of the aisle has a tank, or the order's machine may have
     * worked and an intake of the aisle holds its fluid while the dispatch says that intake waits for a bay
     * ({@code WAREHOUSE_FULL}), a stock keeper's maximum ({@code AT_MAXIMUM}) or a tank crane ({@code NO_TANK_CRANE}).
     * Rebuilt on every pass, never saved; one lookup per loaded intake, and nothing at all without an open fluid order.
     */
    private Set<UUID> fluidResultWaits() {
        if (level == null || level.isClientSide || layout == null)
            return Set.of();
        List<ProductionOrder<ItemKey, RackPosition>> fluidOrders = new ArrayList<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.makesFluid())
                fluidOrders.add(order);
        }
        if (fluidOrders.isEmpty())
            return Set.of();
        boolean anyTank = hasTankCrane();
        Set<String> heldBack = new HashSet<>();
        if (anyTank) {
            for (LocationRecord record : fluidInputStations()) {
                Optional<NoJobReason> reason = dispatch.fluidStationReason(record.position());
                if (reason.isEmpty() || (reason.get() != NoJobReason.WAREHOUSE_FULL
                        && reason.get() != NoJobReason.AT_MAXIMUM && reason.get() != NoJobReason.NO_TANK_CRANE))
                    continue;
                BlockPos pos = layout.rackPos(record.position());
                if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FluidIntakeBlockEntity intake
                        && !intake.isRemoved())
                    intake.buffer().fluid().ifPresent(held -> heldBack.add(PatternFluids.idOf(held.getFluid())));
            }
        }
        Set<UUID> waits = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : fluidOrders) {
            if (!anyTank || order.machineMayWork() && heldBack.contains(order.resultFluid().orElseThrow()))
                waits.add(order.id());
        }
        return waits;
    }

    /**
     * Server: the ids of the fluids an open, engaged fluid order waits for (issue #82, ADR-096 P5): orders whose machine
     * may have worked ({@link ProductionOrder#machineMayWork()}). An intake holding one of them is collected before other
     * crane work ({@code CraneDispatch#collectAwaitedFluid}), and its goggles say so. Empty without such an order.
     */
    public Set<String> awaitedResultFluids() {
        if (productionOrders.isEmpty())
            return Set.of();
        Set<String> fluids = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.makesFluid() && order.machineMayWork())
                fluids.add(order.resultFluid().orElseThrow());
        }
        return fluids;
    }

    /**
     * Server: whether made fluid of {@code fluidId} is on its way into the warehouse (issue #82, ADR-096): a loaded
     * Fluid Intake of the aisle holds it, or a crane carries it on a collect from one. The production station's goggles
     * show their "must reach a Fluid Intake" hint only while this is false. One lookup per intake.
     */
    public boolean fluidAtAnIntake(String fluidId) {
        if (level == null || layout == null)
            return false;
        for (TransportJob<ItemKey, RackPosition> job : dispatch.jobsOnTheirWay()) {
            if (job.type() == JobType.TANK_COLLECT && TankJobs.fluidOf(job)
                    .filter(fluid -> PatternFluids.idOf(fluid.getFluid()).equals(fluidId)).isPresent())
                return true;
        }
        for (LocationRecord record : fluidInputStations()) {
            BlockPos pos = layout.rackPos(record.position());
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FluidIntakeBlockEntity intake
                    && !intake.isRemoved() && intake.buffer().fluid()
                            .filter(held -> PatternFluids.idOf(held.getFluid()).equals(fluidId)).isPresent())
                return true;
        }
        return false;
    }

    /** Millibuckets of the fluid {@code fluidId} the open fluid orders still expect to be produced (issue #82). */
    long outstandingFluid(String fluidId) {
        return productionOrders.outstandingFluid(Objects.requireNonNull(fluidId, "fluidId"));
    }

    /**
     * Server: millibuckets of {@code fluid} the loaded Fluid Intakes of the aisle hold that no collect trip has been
     * planned for yet (issue #82, ADR-096): what they hold less what the collects not yet picked up will take. A picked
     * collect has already left the intake, and every collect on its way is counted by the bays' own room
     * ({@link #tankReturnBays}). 0 on a client or without an aisle.
     */
    long uncollectedAtIntakes(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null)
            return 0L;
        long held = 0L;
        for (LocationRecord record : fluidInputStations()) {
            BlockPos pos = layout.rackPos(record.position());
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FluidIntakeBlockEntity intake
                    && !intake.isRemoved() && intake.buffer().fluid().filter(fluid::equals).isPresent())
                held += intake.buffer().millibuckets();
        }
        if (held <= 0L)
            return 0L;
        long planned = 0L;
        for (TransportJob<ItemKey, RackPosition> job : dispatch.jobsOnTheirWay()) {
            if (job.type() == JobType.TANK_COLLECT && !job.picked()
                    && TankJobs.fluidOf(job).filter(fluid::equals).isPresent())
                planned += Math.max(0, job.plannedAmount());
        }
        return Math.max(0L, held - planned);
    }

    /**
     * Server: the open orders whose tank line waits for a reason that is planned, not a fault (issue #70, ADR-093): no
     * crane with a tank ({@code NO_TANK_CRANE}), no tank crane that could take this line's pour now (not turning,
     * overloaded or busy, its tank holding another fluid, or out of reach of the station or of every bay with the fluid)
     * while a pour of the line could otherwise be planned (fluid left in a bay after every reservation and room at
     * the station), both compartments of the station bound to or claimed by other fluids ({@code STATION_TANK_BOUND}), or a
     * pour crane waiting at the station's full compartment. Their deadline does not run
     * ({@link ProductionOrders#timeOut(long, long, Set)}), as a paused selector order's does not.
     */
    public Set<UUID> tankWaits() {
        if (level == null || level.isClientSide || layout == null || !productionOrders.hasOpenTankLine())
            return Set.of();
        List<StackerCraneBlockEntity> cranes = cranes();
        boolean anyTank = false;
        Set<UUID> waitingAtStation = new HashSet<>();
        for (StackerCraneBlockEntity crane : cranes) {
            if (crane.hasTank())
                anyTank = true;
            if (crane.craneState().phase() == CranePhase.WAITING_FOR_TARGET)
                crane.currentJob().filter(job -> job.type() == JobType.POUR).flatMap(TransportJob::requestId)
                        .ifPresent(waitingAtStation::add);
        }
        PourLedger<ItemKey, FluidKey, RackPosition> ledger = null;
        FillLedger<ItemKey, FluidKey, RackPosition> fills = null;
        // Per station and fluid: whether a tank crane could take a pour of it there now (final review fix): one that
        // holds another fluid, or cannot reach the station while the one that can is busy, serves nothing.
        Map<RackPosition, Map<FluidKey, Boolean>> freeTank = new HashMap<>();
        Set<UUID> waits = new HashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (order.state() != ProductionOrderState.WAITING_FOR_INGREDIENTS)
                continue;
            for (SupplyLine<ItemKey> line : order.lines()) {
                if (!line.isTank() || line.isComplete())
                    continue;
                boolean blocked = !anyTank || waitingAtStation.contains(line.id());
                if (!blocked) {
                    Optional<FluidKey> fluid = tankFluidOf(line);
                    if (fluid.isPresent()) {
                        if (ledger == null)
                            ledger = pourLedger();
                        long room = tankStationRoom(order.station(), fluid.get(), ledger);
                        // No tank crane free now is a planned wait only while a pour of this line is on its way
                        // or could otherwise be planned: fluid left in a bay after every reservation and a
                        // compartment for it. A line whose fluid is gone is a fault, and its deadline runs however
                        // busy the tank cranes are (review fix).
                        if (room < 0L) {
                            blocked = true;
                        } else if (!freeTank.computeIfAbsent(order.station(), station -> new HashMap<>())
                                .computeIfAbsent(fluid.get(), key -> freeTankCraneServes(order.station(), key))) {
                            if (fills == null)
                                fills = fillLedger();
                            blocked = ledger.inFlight(line.id()) > 0L || netBayFluid(fluid.get(), fills, ledger) > 0L;
                        }
                    }
                }
                if (blocked) {
                    waits.add(order.id());
                    break;
                }
            }
        }
        return waits;
    }

    /** {@link CraneDispatch#freeTankCraneServes} over the bays that hold {@code fluid}. */
    private boolean freeTankCraneServes(RackPosition station, FluidKey fluid) {
        List<RackPosition> bays = new ArrayList<>();
        for (LocationCount<RackPosition> entry : fluidStock.locationsOf(fluid))
            bays.add(entry.location());
        return dispatch.freeTankCraneServes(layout, station, fluid, bays);
    }

    /**
     * Millibuckets of {@code fluid} the bays hold beyond every reservation on them (bucket fills of
     * {@link FillLedger#reservedAtBay} and pours of {@link PourLedger#reservedAtBay}): what a new pour could still take,
     * as {@code CraneDispatch}'s tank supply offers it to the planner. Server; GameTests read it too.
     */
    public long tankBayFluid(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        return netBayFluid(fluid, fillLedger(), pourLedger());
    }

    private long netBayFluid(FluidKey fluid, FillLedger<ItemKey, FluidKey, RackPosition> fills,
            PourLedger<ItemKey, FluidKey, RackPosition> pours) {
        long net = 0L;
        for (LocationCount<RackPosition> entry : fluidStock.locationsOf(fluid))
            net += Math.max(0L, entry.count() - fills.reservedAtBay(entry.location())
                    - pours.reservedAtBay(entry.location()));
        return net;
    }

    /**
     * How many filled containers of {@code filledKey} a new fill request of {@code access} may still be promised: the
     * empty containers it may take and the whole containers' worth of fluid not promised yet, whichever is smaller (M31,
     * D5). 0 when the key cannot be filled.
     */
    public long fillableContainers(ItemKey filledKey, StockAccess access) {
        Objects.requireNonNull(filledKey, "filledKey");
        Objects.requireNonNull(access, "access");
        Optional<FillLedger.Recipe<ItemKey, FluidKey>> recipe = fillRecipes.of(filledKey);
        if (recipe.isEmpty())
            return 0L;
        long empties = availableTo(access, recipe.get().emptyKey());
        long fluid = availableFluidTo(access, recipe.get().fluid()) / recipe.get().millibuckets();
        return Math.max(0L, Math.min(empties, fluid));
    }

    /**
     * Server: a <b>fill request</b> for up to {@code containers} filled containers of {@code filledKey}, to be delivered
     * to the output station at {@code stationPos} (M31, issue #21, ADR-073) — the one-portion form for a redstone port and
     * for GameTests; it asks nobody.
     * <p>
     * It is an ordinary request in the one queue, marked {@link RequestKind#FILL}: the same destination check, the same
     * caps, the same merging (into an open fill request of the same key and station only) and the same fairness. The
     * amount is clamped to {@link #fillableContainers}, so the request promises only empty containers and fluid that are
     * there and not promised yet; it is then served by fill trips ({@code JobPlanner#planFill}), never out of the racks.
     * A key that cannot be filled, or nothing to fill it with, answers {@link RequestRejection#NOT_IN_STOCK}.
     *
     * @param maxRemainingPerRequest largest amount one request of this station may wait for, at least 1
     * @param access                 who is asking: a stock rule's reserve of the empty container holds it back from
     *                               {@link StockAccess#AUTOMATION}
     * @throws IllegalArgumentException if {@code containers < 1} or {@code maxRemainingPerRequest < 1}
     */
    public RequestResult requestFillContainers(BlockPos stationPos, ItemKey filledKey, int containers,
            int maxRemainingPerRequest, StockAccess access) {
        Objects.requireNonNull(stationPos, "stationPos");
        Objects.requireNonNull(filledKey, "filledKey");
        Objects.requireNonNull(access, "access");
        if (containers < 1)
            throw new IllegalArgumentException("containers must be at least 1: " + containers);
        if (level == null || level.isClientSide || isRemoved() || layout == null
                || !isRequestDestination(layout, stationPos))
            return RequestResult.rejected(RequestRejection.NO_CONTROLLER);
        return addFill(stationPos, filledKey, containers, maxRemainingPerRequest, access, 0L, 0L);
    }

    /**
     * One fill request of up to {@code containers} filled containers of {@code filledKey} for {@code destination}, which
     * the caller has checked: the shared body of {@link #requestFillContainers} and of every portion of
     * {@link #requestFill}.
     *
     * @param extraEmpties empty containers the request may be promised <b>beyond</b> what the racks hold: the ones a
     *                     production chain the player accepted in the same click is going to make (owner's decision 3).
     *                     Until they arrive the request waits with {@code NO_EMPTY_CONTAINERS}; once they do, the
     *                     request's promise keeps everybody else from taking them
     * @param extraFluidMb fluid the request may be promised <b>beyond</b> what the bays hold: the fluid a production
     *                     chain the player accepted in the same click is going to make (issue #82, ADR-096). Until it
     *                     lands the request waits; once it does, the request's promise ({@link #fillLedger}) holds it
     *                     for this request against Fluid Outputs, tank lines and other fills
     */
    private RequestResult addFill(BlockPos destination, ItemKey filledKey, int containers, int maxRemainingPerRequest,
            StockAccess access, long extraEmpties, long extraFluidMb) {
        Optional<FillLedger.Recipe<ItemKey, FluidKey>> recipe = fillRecipes.of(filledKey);
        if (recipe.isEmpty())
            return RequestResult.rejected(RequestRejection.NOT_IN_STOCK);
        applyRequestCaps();
        long empties = availableTo(access, recipe.get().emptyKey()) + Math.max(0L, extraEmpties);
        // A fluid rule's reserve holds fluid back from automation exactly as an item rule's holds items (M31).
        long fluid = (availableFluidTo(access, recipe.get().fluid()) + Math.max(0L, extraFluidMb))
                / recipe.get().millibuckets();
        long fillable = Math.max(0L, Math.min(empties, fluid));
        RequestQueue.AddResult<ItemKey, BlockPos> added = requests.add(filledKey, containers, destination.immutable(),
                candidate -> candidate.equals(filledKey) ? fillable : 0L, Math.max(1, maxRemainingPerRequest),
                RequestKind.FILL);
        if (added.request().isEmpty()) {
            return switch (added.rejection().orElseThrow()) {
                case QUEUE_FULL -> RequestResult.rejected(RequestRejection.QUEUE_FULL);
                case DESTINATION_FULL -> RequestResult.rejected(RequestRejection.OUTPUT_FULL);
                // The fluid is there and the empty containers are on the shelves, held back from this taker by an
                // item rule's reserve: the reserve's own answer, as for an item port (M15, M31).
                case NOTHING_AVAILABLE -> RequestResult.rejected(fluid > 0L && empties <= 0L
                        && access == StockAccess.AUTOMATION && availableStock(recipe.get().emptyKey()) > 0L
                        ? RequestRejection.RESERVED
                        // The fluid is there and the container is not: the more specific half of "not in stock" (M31).
                        : fluid > 0L && empties <= 0L
                        ? RequestRejection.NO_EMPTY_CONTAINERS
                        // The fluid is there and held back from this taker: the reserve's own answer (M15, M31).
                        : fluid <= 0L && access == StockAccess.AUTOMATION
                                && availableFluid(recipe.get().fluid()) >= recipe.get().millibuckets()
                                ? RequestRejection.RESERVED : RequestRejection.NOT_IN_STOCK);
                case REQUEST_FULL -> RequestResult.rejected(RequestRejection.REQUEST_FULL);
            };
        }
        setChanged();
        markChunkKeepDirty(); // M19: an open request is work
        RetrievalRequest<ItemKey, BlockPos> accepted = added.request().get();
        return RequestResult.accepted(requests.get(accepted.id()).orElse(accepted), added.accepted(), added.merged());
    }

    // --- fluid requests at a terminal (M31, issue #21, ADR-073) ------------------------------------------------------

    /**
     * Server: one cell per fluid the bays hold, as a terminal shows it (M31, {@code docs/warehouse-system.md} §3.9.6):
     * what is stored, what a new request may still claim, what a request for all of it would serve with the empty
     * containers in stock (the Ctrl-click's amount, which the screen never computes itself), and whether there is a
     * container to fill at all — or a production pattern that makes one. Since issue #82 a fluid a production pattern
     * makes has a cell too, even at 0 mB ({@link FluidRowState#MAKEABLE} when nothing is left to promise).
     * <p>
     * <b>Cost.</b> One pass over the fluid index, one over the item index's keys (the empty-container test and every
     * fill measurement are remembered per key, {@code FillRecipes}; the first is sized to the item index, so a push
     * without new item types probes nothing), and one fill ledger for all fluids. A warehouse
     * without fluid in its bays answers at once. Called by a terminal's push, i.e. at most every few ticks per open
     * screen, never per tick.
     */
    public List<TerminalFluids.Row> terminalFluidRows() {
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        // Issue #82: a fluid a pattern makes keeps its cell at 0 mB, like a producible item at zero stock.
        Set<FluidKey> makeableFluids = producibleFluids();
        // Issue #91, R4: a fluid only a selector station without a fluid return makes keeps its cell too, with the reason.
        Set<FluidKey> withoutReturn = fluidsWithoutReturn();
        if (fluidStock.distinctKeys() == 0 && makeableFluids.isEmpty() && withoutReturn.isEmpty())
            return List.of();
        List<ItemKey> empties = emptyContainersInStock();
        FillLedger<ItemKey, FluidKey, RackPosition> ledger = fillLedger();
        Set<FluidKey> shown = new LinkedHashSet<>();
        for (Map.Entry<FluidKey, Long> stored : fluidStock.totals().entrySet()) {
            if (stored.getValue() > 0L)
                shown.add(stored.getKey());
        }
        shown.addAll(makeableFluids);
        shown.addAll(withoutReturn);
        List<FluidKey> fluids = new ArrayList<>(shown);
        fluids.sort(FluidKey.ORDER);
        Set<ItemKey> producible = null;
        List<TerminalFluids.Row> rows = new ArrayList<>(fluids.size());
        for (FluidKey fluid : fluids) {
            long stored = fluidStock.count(fluid);
            long available = Math.max(0L, stored - ledger.owedFluid(fluid));
            List<ContainerPlan.Row<ItemKey>> containers = fillRows(fluid, StockAccess.PLAYER, empties);
            long servable = ContainerPlan.of(containers, available, available, ItemKey.ORDER).servedMb();
            Optional<ItemKey> largest = containers.isEmpty() ? Optional.empty()
                    : Optional.of(containers.getFirst().container());
            int largestMb = containers.isEmpty() ? 0 : containers.getFirst().capacityMb();
            Optional<ItemKey> makeable = Optional.empty();
            boolean makeableFluid = makeableFluids.contains(fluid);
            FluidRowState state;
            if (available <= 0L) {
                // MAKEABLE says "none in stock": with fluid in the bays that open requests promised, the cell stays
                // ALL_PROMISED and its tooltip adds that a pattern makes more.
                if (makeableFluid && stored <= 0L)
                    state = FluidRowState.MAKEABLE;
                else if (stored <= 0L && withoutReturn.contains(fluid))
                    state = FluidRowState.NO_FLUID_RETURN;
                else
                    state = FluidRowState.ALL_PROMISED;
            } else if (containers.isEmpty()) {
                if (producible == null)
                    producible = producibleKeys();
                makeable = makeableContainer(fluid, producible, Long.MAX_VALUE).map(ContainerPlan.Row::container);
                state = makeable.isPresent() ? FluidRowState.NO_EMPTY_CONTAINERS_MAKEABLE
                        : FluidRowState.NO_EMPTY_CONTAINERS;
            } else {
                state = FluidRowState.OK;
            }
            rows.add(new TerminalFluids.Row(fluid, stored, available, servable, state, largest, largestMb,
                    makeable, makeableFluid));
        }
        return List.copyOf(rows);
    }

    /** The item keys in stock that are empty fluid containers, in {@link ItemKey#ORDER}. */
    private List<ItemKey> emptyContainersInStock() {
        List<ItemKey> empties = new ArrayList<>();
        fillRecipes.expectItemTypes(stock.distinctKeys());
        for (Map.Entry<ItemKey, Long> stored : stock.totals().entrySet()) {
            if (stored.getValue() > 0L && fillRecipes.isEmptyContainer(stored.getKey()))
                empties.add(stored.getKey());
        }
        empties.sort(ItemKey.ORDER);
        return empties;
    }

    /**
     * The empty containers of {@code empties} that {@code fluid} fills whole and that drain back to exactly what they
     * were, each with what {@code access} may still be promised of it, largest capacity first and at most
     * {@value ContainerPlan#MAX_PORTIONS} kinds. A container nothing is available of is left out.
     */
    private List<ContainerPlan.Row<ItemKey>> fillRows(FluidKey fluid, StockAccess access, List<ItemKey> empties) {
        List<ContainerPlan.Row<ItemKey>> rows = new ArrayList<>();
        for (ItemKey empty : empties) {
            Optional<FluidContainers.Filled> filled = fillRecipes.fillOf(empty, fluid);
            if (filled.isEmpty())
                continue;
            long available = availableTo(access, empty);
            if (available > 0L)
                rows.add(new ContainerPlan.Row<>(empty, filled.get().filled(), filled.get().millibuckets(), available));
        }
        rows.sort(Comparator.comparingInt((ContainerPlan.Row<ItemKey> row) -> row.capacityMb()).reversed()
                .thenComparing(ContainerPlan.Row::container, ItemKey.ORDER));
        return rows.size() <= ContainerPlan.MAX_PORTIONS ? rows
                : new ArrayList<>(rows.subList(0, ContainerPlan.MAX_PORTIONS));
    }

    /**
     * The largest empty container a production pattern of this aisle makes that {@code fluid} fills and that holds at
     * most {@code atMostMb}, as a row with nothing available (owner's decision 3: offer to make containers).
     */
    private Optional<ContainerPlan.Row<ItemKey>> makeableContainer(FluidKey fluid, Set<ItemKey> producible,
            long atMostMb) {
        ContainerPlan.Row<ItemKey> best = null;
        for (ItemKey key : producible) {
            if (!fillRecipes.isEmptyContainer(key))
                continue;
            Optional<FluidContainers.Filled> filled = fillRecipes.fillOf(key, fluid);
            if (filled.isEmpty() || filled.get().millibuckets() > atMostMb)
                continue;
            ContainerPlan.Row<ItemKey> row = new ContainerPlan.Row<>(key, filled.get().filled(),
                    filled.get().millibuckets(), 0L);
            if (best == null || row.capacityMb() > best.capacityMb() || (row.capacityMb() == best.capacityMb()
                    && ItemKey.ORDER.compare(row.container(), best.container()) < 0))
                best = row;
        }
        return Optional.ofNullable(best);
    }

    /**
     * A fluid request measured: the question it raises, the chain that would make its containers, if any, whether a
     * fluid make (issue #82) failed for want of containers rather than of fluid, and the fluid chain's own refusal when
     * it made less than was wanted (or nothing) and the item it names.
     */
    private record FillMeasure(FluidQuestion<ItemKey, FluidKey> question,
                               @Nullable ProductionPlan<ItemKey, RackPosition> makePlan,
                               boolean madeFluidLacksContainers, Optional<PlanRefusal> madeRefusal,
                               Optional<ItemKey> madeAbout) {
    }

    /**
     * The fluid make of a measurement (issue #82, ADR-096, plan P7): what would be made, and why not more.
     *
     * @param make            the fluid make, empty when nothing can be made and held
     * @param lacksContainers whether containers (stocked and made) bound it to less than the bays lack, rather than the
     *                        fluid chain or a rest no container is small enough for
     * @param fluidBound      whether the fluid chain promised less than the containers would hold
     * @param refusal         why the fluid chain promised less (or nothing): the planner's refusal, or the limit that
     *                        shortened it; empty when it was not the fluid chain that bound
     * @param about           the item {@code refusal} names; present exactly when it is
     */
    private record MadeFluid(Optional<FluidQuestion.FluidMake<ItemKey>> make, boolean lacksContainers,
                             boolean fluidBound, Optional<PlanRefusal> refusal, Optional<ItemKey> about) {
        static final MadeFluid NONE = new MadeFluid(Optional.empty(), false, false, Optional.empty(),
                Optional.empty());

        static MadeFluid noContainer() {
            return new MadeFluid(Optional.empty(), true, false, Optional.empty(), Optional.empty());
        }
    }

    /**
     * What a request for {@code askedMb} of {@code fluid} to {@code destination} would mean right now: the containers
     * ({@link ContainerPlan}, greedy and largest first), the trips, the shortfall, the station's room, the reserves,
     * and — for a player, when the racks hold too few containers and a pattern makes more — the chain that would make
     * them (the planner behind {@link #previewProduction}, side-effect free). Since issue #82 also, for a player, when
     * the bays hold less of the fluid than was asked for and a pattern makes it, the fluid that would be made first
     * ({@link #measureMadeFluid}). Nothing is promised.
     */
    private FillMeasure measureFill(BlockPos destination, FluidKey fluid, long askedMb, StockAccess access) {
        List<ContainerPlan.Row<ItemKey>> rows = fillRows(fluid, access, emptyContainersInStock());
        long fluidAvailable = availableFluidTo(access, fluid);
        ContainerPlan<ItemKey> plan = ContainerPlan.of(rows, askedMb, fluidAvailable, ItemKey.ORDER);
        long target = Math.min(plan.askedMb(), fluidAvailable);
        Optional<FluidQuestion.MakeOffer<ItemKey>> make = Optional.empty();
        ProductionPlan<ItemKey, RackPosition> makePlan = null;
        boolean shortOfContainers = plan.shortfall() == ContainerPlan.Shortfall.NO_CONTAINERS
                || plan.shortfall() == ContainerPlan.Shortfall.NOT_ENOUGH_CONTAINERS;
        if (access == StockAccess.PLAYER && shortOfContainers && target > plan.servedMb()) {
            long left = target - plan.servedMb();
            Optional<ContainerPlan.Row<ItemKey>> makeable = makeableContainer(fluid, producibleKeys(), left);
            if (makeable.isPresent()) {
                ContainerPlan.Row<ItemKey> row = makeable.get();
                int wanted = (int) Math.min(Integer.MAX_VALUE, left / row.capacityMb());
                ProductionPlan<ItemKey, RackPosition> chain = planProduction(productionPlanInput(aislePatterns(),
                        StockAvailability.of(stockRules(), access, availabilityLookup()), access), row.container(), wanted)
                        .flatMap(ProductionPlanResult::plan).orElse(null);
                int count = chain == null ? 0 : (int) Math.min(wanted, chain.rootPromise());
                if (count >= 1) {
                    make = Optional.of(new FluidQuestion.MakeOffer<>(row.container(), row.filled(), row.capacityMb(),
                            count));
                    makePlan = chain;
                }
            }
        }
        // Issue #82, plan P7: the fluid itself is short and a pattern makes it. Today's container offer above is
        // unchanged; the made fluid is added on top of it, for a player only.
        MadeFluid made = MadeFluid.NONE;
        boolean fluidShort = plan.askedMb() > fluidAvailable;
        if (access == StockAccess.PLAYER && fluidShort && producibleFluids().contains(fluid))
            made = measureMadeFluid(fluid, rows, plan, target, make, access);
        Optional<FluidQuestion.FluidMake<ItemKey>> makeFluid = made.make();
        long madeMb = makeFluid.map(FluidQuestion.FluidMake::millibuckets).orElse(0L);
        long fromStock = plan.servedMb() + make.map(FluidQuestion.MakeOffer::millibuckets).orElse(0L);
        long served = fromStock + madeMb;
        ContainerPlan.Shortfall shortfall;
        if (served >= plan.askedMb()) {
            shortfall = ContainerPlan.Shortfall.NONE;
        } else if (makeFluid.isPresent() || made.lacksContainers()) {
            // What could be made is all that is offered: the fluid chain, the containers or a rest smaller than any
            // container bound it.
            shortfall = made.fluidBound() ? ContainerPlan.Shortfall.NOT_ENOUGH_FLUID
                    : !made.lacksContainers() ? ContainerPlan.Shortfall.NO_CONTAINER_FITS
                    : plan.containersInStock() == 0L && make.isEmpty() && makeFluid.isEmpty()
                    ? ContainerPlan.Shortfall.NO_CONTAINERS : ContainerPlan.Shortfall.NOT_ENOUGH_CONTAINERS;
        } else {
            shortfall = served >= target ? ContainerPlan.Shortfall.NOT_ENOUGH_FLUID : plan.shortfall();
        }
        List<ContainerPlan.Portion<ItemKey>> all = new ArrayList<>(plan.portions());
        make.ifPresent(offer -> all.add(new ContainerPlan.Portion<>(offer.container(), offer.filled(),
                offer.capacityMb(), offer.count())));
        makeFluid.ifPresent(fluidMake -> all.addAll(fluidMake.portions()));
        int trips = FillTrips.of(all, WarehouseControllerBlockEntity::perTrip);
        int perTrip = all.isEmpty() ? 1 : perTrip(all.getFirst());
        int stationSlots = all.isEmpty() ? 0 : roomAt(destination, all.getFirst().filled());
        StockRules<ItemKey> rules = stockRules();
        List<FluidQuestion.ReservedEmpties<ItemKey>> reserves = new ArrayList<>();
        if (rules.governingCount() > 0) {
            for (ContainerPlan.Portion<ItemKey> portion : plan.portions()) {
                long available = availableStock(portion.container());
                long fromReserve = rules.fromReserve(portion.container(), available, portion.count());
                if (fromReserve > 0L)
                    reserves.add(new FluidQuestion.ReservedEmpties<>(portion.container(), fromReserve,
                            rules.heldBack(portion.container(), available)));
            }
        }
        // A fluid rule's reserve, named for a player exactly as an item rule's is (M15, M31): it does not hold a player
        // back, it is said. Made fluid comes out of no reserve.
        StockRules<FluidKey> fluidRules = fluidStockRules();
        long fluidFromReserve = fluidRules.fromReserve(fluid, fluidAvailable, fromStock);
        long fluidReserved = fluidFromReserve > 0L ? fluidRules.heldBack(fluid, fluidAvailable) : 0L;
        // The smallest container a click fills: of the racks, or of the made fluid's containers when the racks have none.
        int smallestStep = plan.smallestStep();
        for (ContainerPlan.Portion<ItemKey> portion : makeFluid.map(FluidQuestion.FluidMake::portions)
                .orElse(List.of()))
            smallestStep = smallestStep == 0 ? portion.capacityMb() : Math.min(smallestStep, portion.capacityMb());
        FluidQuestion<ItemKey, FluidKey> question = new FluidQuestion<>(fluid, plan.askedMb(), served,
                plan.portions(), make, trips, perTrip, shortfall, fluidAvailable, plan.containersInStock(),
                smallestStep, stationSlots, fluidFromReserve, fluidReserved, reserves, makeFluid);
        return new FillMeasure(question, makePlan, made.lacksContainers() && makeFluid.isEmpty(), made.refusal(),
                made.about());
    }

    /**
     * The fluid a player's request would have made first, because the bays hold less than was asked for (issue #82,
     * ADR-096, plan P7). Side-effect free.
     * <p>
     * The made fluid is sized in <b>whole containers</b> for what the bays lack plus the stock fluid that no stock
     * portion takes (less than one container of it, which only shares a container with made fluid): first the empty
     * containers the stock portions left ({@code rows} less {@code plan}'s portions), then, for what they cannot hold,
     * {@code k} containers a pattern makes ({@link #makeableContainer}). With a container offer {@code make} those are
     * of the offer's container kind, so one chain makes both. The fluid made is exactly what its containers hold; the
     * stock rest it covers stays in the bays. Both chains are then checked together against <b>one</b> snapshot
     * ({@link SequentialPlans}): the container chain for {@code c0 + k} first (the container offer keeps its share),
     * then the fluid chain. When either promises less, the made fluid shrinks to the largest whole-container amount
     * both promise, and is checked once more; when that still falls short, nothing is made.
     */
    private MadeFluid measureMadeFluid(FluidKey fluid, List<ContainerPlan.Row<ItemKey>> rows, ContainerPlan<ItemKey> plan,
            long target, Optional<FluidQuestion.MakeOffer<ItemKey>> make, StockAccess access) {
        long left = plan.askedMb() - target;
        if (left < 1L)
            return MadeFluid.NONE;
        // The stock fluid no stock portion and no made container of the offer takes: it fills no container alone.
        long stockRest = Math.max(0L, target - plan.servedMb() - make.map(FluidQuestion.MakeOffer::millibuckets)
                .orElse(0L));
        long wanted = left + stockRest;
        List<ContainerPlan.Row<ItemKey>> rowsLeft = rowsLeftAfter(rows, plan.portions());
        ContainerPlan<ItemKey> fromEmpties = ContainerPlan.of(rowsLeft, wanted, wanted, ItemKey.ORDER);
        long rest = wanted - fromEmpties.servedMb();
        Set<ItemKey> producible = producibleKeys();
        Optional<ContainerPlan.Row<ItemKey>> madeRow;
        if (rest < 1L) {
            madeRow = Optional.empty();
        } else if (make.isPresent()) {
            // One chain makes every container of this click: the offer's container kind, when it fits the rest, even
            // where a pattern makes a larger kind.
            madeRow = make.get().rowFor(rest);
        } else {
            madeRow = makeableContainer(fluid, producible, rest);
        }
        int c0 = make.map(FluidQuestion.MakeOffer::count).orElse(0);
        int capacity = madeRow.map(ContainerPlan.Row::capacityMb).orElse(1);
        int k = madeRow.map(row -> (int) Math.min(Integer.MAX_VALUE - c0, rest / row.capacityMb())).orElse(0);
        if (fromEmpties.servedMb() + (long) k * capacity < 1L)
            return MadeFluid.noContainer();
        ProductionPlanInput<ItemKey, RackPosition> snapshot = productionPlanInput(aislePatterns(),
                StockAvailability.of(stockRules(), access, availabilityLookup()), access);
        String fluidId = PatternFluids.idOf(fluid.getFluid());
        ItemKey container = madeRow.map(ContainerPlan.Row::container).orElse(null);
        boolean lacksContainers = false;
        boolean fluidBound = false;
        // Why the fluid chain promised less than it was asked for, kept so the player is told (sugar missing, no room
        // in the bays) instead of a bare "not in stock" or an unexplained shortfall.
        Optional<PlanRefusal> refusal = Optional.empty();
        Optional<ItemKey> about = Optional.empty();
        for (int attempt = 0; attempt < 2; attempt++) {
            long madeMb = fromEmpties.servedMb() + (long) k * capacity;
            if (madeMb < 1L)
                return new MadeFluid(Optional.empty(), lacksContainers, fluidBound, refusal, about);
            SequentialPlans<ItemKey, RackPosition> chains = SequentialPlans.over(snapshot);
            long containersPromised = Long.MAX_VALUE;
            ItemKey chainContainer = container != null ? container
                    : make.map(FluidQuestion.MakeOffer::container).orElse(null);
            if (c0 + k > 0 && chainContainer != null)
                containersPromised = chains.plan(chainContainer, c0 + k).plan().map(ProductionPlan::rootPromise)
                        .orElse(0L);
            ProductionPlanResult<ItemKey, RackPosition> fluidChain = chains.planFluid(fluidId, madeMb);
            long fluidPromised = fluidChain.plan().map(ProductionPlan::rootPromise).orElse(0L);
            if (fluidPromised < madeMb && refusal.isEmpty()) {
                Optional<PlanRefusal> why = fluidChain.refusal().or(fluidChain::limit);
                Optional<ItemKey> named = (fluidChain.refusal().isPresent() ? fluidChain.about()
                        : fluidChain.limitAbout()).or(() -> bucketKeyOf(fluid));
                if (why.isPresent() && named.isPresent()) {
                    refusal = why;
                    about = named;
                }
            }
            boolean containersFit = containersPromised >= c0 + k;
            if (containersFit && fluidPromised >= madeMb) {
                List<ContainerPlan.Portion<ItemKey>> portions = new ArrayList<>(fromEmpties.portions());
                if (k > 0)
                    portions.add(new ContainerPlan.Portion<>(madeRow.get().container(), madeRow.get().filled(),
                            capacity, k));
                // Less than wanted is made because the fluid chain promised less, for want of containers to fill it
                // into, or because what is left is smaller than every container there is.
                long unheld = wanted - madeMb;
                boolean containerShort = !fluidBound && unheld >= 1L
                        && (rows.stream().anyMatch(row -> row.capacityMb() <= unheld)
                        || makeableContainer(fluid, producible, unheld).isPresent());
                return new MadeFluid(Optional.of(FluidQuestion.FluidMake.of(portions, k)), containerShort, fluidBound,
                        fluidBound ? refusal : Optional.empty(), fluidBound ? about : Optional.empty());
            }
            if (attempt == 1)
                break;
            // Shrink to what both chains promise, in whole containers: empties first, then made containers.
            if (!containersFit) {
                lacksContainers = true;
                k = (int) Math.max(0L, Math.min(k, containersPromised - c0));
            }
            if (fluidPromised < madeMb) {
                lacksContainers = false;
                fluidBound = true;
                fromEmpties = ContainerPlan.of(rowsLeft, fluidPromised, fluidPromised, ItemKey.ORDER);
                k = (int) Math.max(0L, Math.min(k, (fluidPromised - fromEmpties.servedMb()) / capacity));
            }
        }
        return new MadeFluid(Optional.empty(), lacksContainers, fluidBound, fluidBound ? refusal : Optional.empty(),
                fluidBound ? about : Optional.empty());
    }

    /** The bucket that names {@code fluid} in a refusal, or empty for a fluid without one. */
    private static Optional<ItemKey> bucketKeyOf(FluidKey fluid) {
        Item bucket = fluid.getFluid().getBucket();
        return bucket == Items.AIR ? Optional.empty() : Optional.of(ItemKey.of(bucket));
    }

    /** {@code rows} less what {@code portions} take of each container: what is left for a second plan. */
    private static List<ContainerPlan.Row<ItemKey>> rowsLeftAfter(List<ContainerPlan.Row<ItemKey>> rows,
            List<ContainerPlan.Portion<ItemKey>> portions) {
        Map<ItemKey, Long> taken = new HashMap<>();
        for (ContainerPlan.Portion<ItemKey> portion : portions)
            taken.merge(portion.container(), (long) portion.count(), Long::sum);
        List<ContainerPlan.Row<ItemKey>> left = new ArrayList<>(rows.size());
        for (ContainerPlan.Row<ItemKey> row : rows) {
            long available = row.available() - taken.getOrDefault(row.container(), 0L);
            if (available > 0L)
                left.add(new ContainerPlan.Row<>(row.container(), row.filled(), row.capacityMb(), available));
        }
        return left;
    }

    /** Containers of one portion a single crane trip carries: as many as the head may hold of the empty and the filled. */
    private static int perTrip(ContainerPlan.Portion<ItemKey> portion) {
        return Math.max(1, Math.min(InventoryGrabber.carryLimitFor(portion.container()),
                InventoryGrabber.carryLimitFor(portion.filled())));
    }

    /** How many of {@code key} the station at {@code pos} could take right now; 0 when there is none. */
    private int roomAt(BlockPos pos, ItemKey key) {
        if (level == null || !level.isLoaded(pos))
            return 0;
        return level.getBlockEntity(pos) instanceof WarehouseStationBlockEntity station ? station.roomFor(key) : 0;
    }

    /**
     * Server: a player's request for {@code askedMb} of {@code fluid}, filled into empty containers from the racks and
     * delivered to {@code destination} (M31, issue #21, ADR-073, {@code docs/warehouse-system.md} §3.9.6).
     * <p>
     * <b>It always asks first.</b> The request is measured ({@link #measureFill}) and the question is the answer unless
     * {@code acknowledged} names exactly that question ({@link FluidAcknowledgement#covers}); a warehouse that moved
     * since the question is asked about again. A request that can serve nothing is refused instead —
     * {@link RequestRejection#NO_EMPTY_CONTAINERS} when the fluid is there and no container is (and no pattern makes
     * one), {@link RequestRejection#NOT_IN_STOCK} when the fluid is not — unless what is missing is a container small
     * enough, which the question explains with no Fetch.
     * <p>
     * <b>On consent</b> the queue is checked first ({@link RequestQueue#roomFor}): when the station's cap or the queue's
     * cannot take a request for every portion, the click is refused with {@link RequestRejection#OUTPUT_FULL} or
     * {@link RequestRejection#QUEUE_FULL} and nothing is started. Otherwise the plan is decomposed into <b>one fill
     * request per portion</b> — ordinary requests in the one queue, kind {@link RequestKind#FILL}, each clamped to what
     * is there at that moment. The made portion comes last and may be promised the containers its chain makes; the
     * chain is started only once that request is accepted, for no more containers than it was granted, with no backing
     * request ({@code startProductionPlan(plan, null)}, the restock shape: the made containers land in stock), and the
     * request is held to what the started chain promises. It waits with {@code NO_EMPTY_CONTAINERS} until they arrive.
     * <p>
     * <b>Made fluid</b> (issue #82, ADR-096): a player may ask for more than the bays hold, also for a fluid they hold
     * none of, when a pattern of the aisle makes it. The question then serves what is there and offers to make the rest
     * ({@link FluidQuestion#makeFluid}); on consent each of its portions is one more fill request promised the fluid
     * (and, for the last portion, the containers) its chains are going to make, then one container chain for the offer's
     * and the made fluid's containers and one fluid chain ({@link #makeFluid}) are started with no backing request; the
     * made fluid lands in a bay through a Fluid Intake as stock, and the fill ledger holds it for those requests. Each
     * request is held to what the chains promise. A fluid that could be made with no container to fill it into is
     * refused {@link RequestRejection#NO_EMPTY_CONTAINERS}; automation is never offered made fluid. (Since issue #84,
     * ADR-098, a Fluid Output may have its pending fluid made through {@link #makeFluidFor}; fill requests are still
     * never offered made fluid.)
     *
     * @param maxMb largest amount one click may ask for, in mB; {@code askedMb} is clamped to it
     * @return the question, or the resolved request: the first fill request made and the containers granted in all
     */
    public TerminalFluidOutcome requestFill(BlockPos destination, FluidKey fluid, long askedMb, long maxMb,
            StockAccess access, FluidAcknowledgement acknowledged) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(acknowledged, "acknowledged");
        if (askedMb < 1L)
            return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.INVALID_AMOUNT));
        if (level == null || level.isClientSide || isRemoved() || layout == null
                || !isRequestDestination(layout, destination))
            return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NO_CONTROLLER));
        // A fluid the bays do not hold can still be asked for by a player when a pattern makes it (issue #82).
        if (fluidStock.count(fluid) <= 0L && access == StockAccess.PLAYER && !producibleFluids().contains(fluid)
                && fluidsWithoutReturn().contains(fluid))
            // Issue #91, R4: only a selector station without a fluid return makes it; say so, not "not in stock".
            return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NO_FLUID_RETURN));
        if (fluidStock.count(fluid) <= 0L && (access != StockAccess.PLAYER || !producibleFluids().contains(fluid)))
            return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NOT_IN_STOCK));
        long asked = Math.min(askedMb, Math.max(1L, maxMb));
        FillMeasure measured = measureFill(destination, fluid, asked, access);
        FluidQuestion<ItemKey, FluidKey> question = measured.question();
        if (!question.canFetch()) {
            // The fluid could be made, but nothing could hold it: no empty container, and none a pattern makes.
            if (measured.madeFluidLacksContainers())
                return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NO_EMPTY_CONTAINERS));
            // Nothing could be made: the fluid chain's own refusal names what is in the way (issue #82).
            if (question.fluidAvailableMb() <= 0L && measured.madeRefusal().isPresent())
                return TerminalFluidOutcome.of(RequestResult.rejected(madeFluidRejection(measured.madeRefusal().get()),
                        measured.madeRefusal().get(), measured.madeAbout().orElseThrow()));
            if (question.fluidAvailableMb() <= 0L)
                return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NOT_IN_STOCK));
            if (question.shortfall() == ContainerPlan.Shortfall.NO_CONTAINERS)
                return TerminalFluidOutcome.of(RequestResult.rejected(RequestRejection.NO_EMPTY_CONTAINERS));
            return TerminalFluidOutcome.asking(question);
        }
        if (!acknowledged.covers(question))
            return TerminalFluidOutcome.asking(question);
        Optional<FluidQuestion.MakeOffer<ItemKey>> offer = measured.makePlan() == null ? Optional.empty()
                : question.make();
        Optional<FluidQuestion.FluidMake<ItemKey>> fluidMake = question.makeFluid();
        // Room first: a chain that makes containers is only started once its fill request is in the queue, and nothing
        // is started when the queue cannot take every portion's request (the station's cap or the queue's).
        applyRequestCaps();
        List<ItemKey> filledKeys = new ArrayList<>();
        for (ContainerPlan.Portion<ItemKey> portion : question.portions())
            filledKeys.add(portion.filled());
        offer.ifPresent(made -> filledKeys.add(made.filled()));
        fluidMake.ifPresent(made -> made.portions().forEach(portion -> filledKeys.add(portion.filled())));
        Optional<RequestQueue.Rejection> noRoom = requests.roomFor(destination.immutable(), filledKeys,
                RequestKind.FILL);
        if (noRoom.isPresent())
            return TerminalFluidOutcome.of(RequestResult.rejected(noRoom.get() == RequestQueue.Rejection.QUEUE_FULL
                    ? RequestRejection.QUEUE_FULL : RequestRejection.OUTPUT_FULL));
        FillGrants grants = new FillGrants();
        for (ContainerPlan.Portion<ItemKey> portion : question.portions())
            grants.add(addFill(destination, portion.filled(), portion.count(),
                    maxContainers(maxMb, portion.capacityMb()), access, 0L, 0L), portion.count());
        // The made portions are promised what their chains are going to make; the chains are started only once those
        // requests are accepted, and for no more than they were granted.
        PortionGrant offerGrant = null;
        if (offer.isPresent()) {
            FluidQuestion.MakeOffer<ItemKey> make = offer.get();
            offerGrant = grants.add(addFill(destination, make.filled(), make.count(),
                    maxContainers(maxMb, make.capacityMb()), access, make.count(), 0L), make.count());
        }
        List<PortionGrant> madeFluidGrants = new ArrayList<>();
        PortionGrant madeContainerGrant = null;
        if (fluidMake.isPresent()) {
            List<ContainerPlan.Portion<ItemKey>> portions = fluidMake.get().portions();
            int madeContainers = fluidMake.get().madeContainers();
            for (int i = 0; i < portions.size(); i++) {
                ContainerPlan.Portion<ItemKey> portion = portions.get(i);
                boolean madeHere = i == portions.size() - 1 && madeContainers > 0;
                PortionGrant grant = grants.add(addFill(destination, portion.filled(), portion.count(),
                        maxContainers(maxMb, portion.capacityMb()), access, madeHere ? portion.count() : 0L,
                        portion.millibuckets()), portion.count());
                grant.capacityMb = portion.capacityMb();
                madeFluidGrants.add(grant);
                if (madeHere)
                    madeContainerGrant = grant;
            }
        }
        // One chain makes every container of this click: the container offer's and the made fluid's.
        int containersWanted = (offerGrant == null ? 0 : offerGrant.granted)
                + (madeContainerGrant == null ? 0 : madeContainerGrant.granted);
        if (containersWanted > 0) {
            ItemKey container = offer.map(FluidQuestion.MakeOffer::container).orElseGet(() -> fluidMake.orElseThrow()
                    .portions().getLast().container());
            int made = startMadeContainers(measured.makePlan(), container, containersWanted, access);
            // The chain makes fewer than were promised (or nothing): the made fluid's containers give way first, then
            // the container offer's; each request is held to what is being made.
            int missing = containersWanted - made;
            if (madeContainerGrant != null)
                missing -= grants.cut(madeContainerGrant, missing);
            if (offerGrant != null)
                grants.cut(offerGrant, missing);
        }
        if (!madeFluidGrants.isEmpty()) {
            long grantedMb = 0L;
            for (PortionGrant grant : madeFluidGrants)
                grantedMb += (long) grant.granted * grant.capacityMb;
            long making = grantedMb < 1L ? 0L : makeFluid(fluid, grantedMb, access);
            // The fluid chain promises less (or nothing): the last portions give up whole containers for the rest.
            long missingMb = grantedMb - making;
            for (int i = madeFluidGrants.size() - 1; i >= 0 && missingMb > 0L; i--) {
                PortionGrant grant = madeFluidGrants.get(i);
                int drop = (int) Math.min(grant.granted, (missingMb + grant.capacityMb - 1) / grant.capacityMb);
                missingMb -= (long) grants.cut(grant, drop) * grant.capacityMb;
            }
        }
        if (grants.first == null || grants.granted() < 1)
            return TerminalFluidOutcome.of(grants.refused != null ? grants.refused
                    : RequestResult.rejected(RequestRejection.NOT_IN_STOCK));
        // Less was made than asked for because of the fluid chain: the accepted result says why, as an item click does.
        return TerminalFluidOutcome.of(RequestResult.accepted(requests.get(grants.first.id()).orElse(grants.first),
                grants.granted(), grants.merged, 0, measured.madeRefusal(), measured.madeAbout()));
    }

    /**
     * The coarse rejection behind a fluid chain's refusal (issue #82): a safety stop and a full order queue are told apart
     * from a plain "not in stock", as for an item ({@link #nothingAvailableReason}).
     */
    private static RequestRejection madeFluidRejection(PlanRefusal refusal) {
        return switch (refusal) {
            case PAUSED -> RequestRejection.PRODUCTION_PAUSED;
            case ORDERS_BUSY -> RequestRejection.PRODUCTION_BUSY;
            default -> RequestRejection.NOT_IN_STOCK;
        };
    }

    /** One portion's fill request in a consent: what it was granted, and its container's capacity. */
    private static final class PortionGrant {
        @Nullable
        private final UUID requestId;
        private int granted;
        private int capacityMb = 1;

        private PortionGrant(@Nullable UUID requestId, int granted) {
            this.requestId = requestId;
            this.granted = granted;
        }
    }

    /**
     * The fill requests one consent made (issue #82): every portion's grant, the first request, the first refusal, and
     * the cuts that hold a made portion to what its chain makes.
     */
    private final class FillGrants {
        private final List<PortionGrant> all = new ArrayList<>();
        @Nullable
        private RetrievalRequest<ItemKey, BlockPos> first;
        @Nullable
        private RequestResult refused;
        private boolean merged;

        PortionGrant add(RequestResult result, int count) {
            if (!result.isAccepted()) {
                refused = refused == null ? result : refused;
                PortionGrant none = new PortionGrant(null, 0);
                all.add(none);
                return none;
            }
            RetrievalRequest<ItemKey, BlockPos> request = result.request().orElseThrow();
            PortionGrant grant = new PortionGrant(request.id(), Math.min(count, result.granted()));
            all.add(grant);
            merged |= result.merged();
            if (first == null)
                first = request;
            return grant;
        }

        /** Takes up to {@code amount} containers off {@code grant} and its request; returns how many it took. */
        int cut(PortionGrant grant, int amount) {
            int cut = Math.max(0, Math.min(amount, grant.granted));
            if (cut < 1 || grant.requestId == null)
                return 0;
            grant.granted -= cut;
            requests.reduce(grant.requestId, cut);
            return cut;
        }

        int granted() {
            int total = 0;
            for (PortionGrant grant : all)
                total += grant.granted;
            return total;
        }
    }

    /** Largest number of containers of {@code capacityMb} one click bounded by {@code maxMb} may ask for, at least 1. */
    private static int maxContainers(long maxMb, int capacityMb) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, Math.max(1L, maxMb) / capacityMb));
    }

    /**
     * Starts the accepted chain that makes {@code count} empty containers of {@code container} for a fluid click, with
     * no backing request (the restock shape: the made containers land in stock). The preview may have planned whole runs
     * for more than that; the chain is then re-walked for exactly {@code count}, from the same snapshot, as a click's
     * chain is.
     *
     * @return how many containers the started chain promises, at most {@code count}; 0 when nothing was started
     */
    private int startMadeContainers(@Nullable ProductionPlan<ItemKey, RackPosition> preview, ItemKey container,
            int count, StockAccess access) {
        ProductionPlan<ItemKey, RackPosition> chain = preview;
        // No preview, or one for another amount (the made fluid's containers join the offer's, issue #82): re-walked.
        if (chain == null || chain.rootPromise() != count)
            chain = planProduction(productionPlanInput(aislePatterns(), StockAvailability.of(stockRules(), access,
                    availabilityLookup()), access), container, count).flatMap(ProductionPlanResult::plan).orElse(null);
        return chain == null ? 0 : Math.min(count, startProductionPlan(chain, null));
    }

    /** Applies the configured caps of the request queue before a request is added or its room is checked. */
    private void applyRequestCaps() {
        requests.setMaxOpenRequests(configuredMaxOpenRequests());
        requests.setMaxOpenRequestsPerDestination(Math.max(RequestQueue.MIN_OPEN_REQUESTS,
                WareworksConfig.maxOpenRequestsPerOutput()));
    }

    /**
     * The stock rules that govern this aisle (M15, issue #3): the controller's own copy of what the warehouse stock
     * keepers of the aisle hold, in a stable order. Everything that gates item movement asks this copy and never a
     * keeper's block entity, so nothing can be stored past a maximum, and nothing reserved handed out, while a
     * keeper's chunk happens to be unloaded (the M8 cold-cache lesson).
     * <p>
     * The copy is saved with this controller and refreshed whenever a keeper joins, changes or leaves
     * ({@link AisleStockRules}), so an aisle without keepers answers neutrally ({@code Long.MAX_VALUE} of headroom, no
     * reserve) and behaves exactly as it did before M15.
     */
    public StockRules<ItemKey> stockRules() {
        return stockRules.rules();
    }

    /**
     * The aisle's <b>fluid</b> rules (M31, issue #21, ADR-073): the stock keeper rows that count the fluid of their
     * filled container, keyed by the fluid and counted in millibuckets, from the same saved copy as
     * {@link #stockRules()}. Their maximum bounds what the crane stores into a fluid bay
     * ({@link #fluidContainerHeadroom}), their reserve holds fluid back from {@link StockAccess#AUTOMATION}
     * ({@link #availableFluidTo}), and their minimum is restocked through a fluid result pattern (issue #83, ADR-097). Empty for every aisle without
     * such a row, which then behaves exactly as before.
     */
    public StockRules<FluidKey> fluidStockRules() {
        return stockRules.fluidRules();
    }

    /**
     * What this warehouse knows about one fluid, as a fluid rule is judged against it (M31): what the bays hold, what a
     * transport job is carrying into a bay ({@link #inboundFluid}), what the open fluid orders still expect to be made
     * ({@link ProductionOrders#outstandingFluid}, issue #83, ADR-097: restock and terminal orders alike, so a keeper's
     * fluid row never orders again while its first order is in a machine or its fluid stands uncollected at an intake),
     * and what a new fill request may still claim ({@link #availableFluid}). All in millibuckets. A fluid with data
     * components is never a pattern's result ({@code FluidResults#canReturnThroughIntake}), so nothing is expected of
     * one.
     */
    public StockLevels fluidStockLevelsOf(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        long expected = fluid.equals(FluidKey.of(fluid.getFluid()))
                ? productionOrders.outstandingFluid(PatternFluids.idOf(fluid.getFluid())) : 0L;
        return new StockLevels(fluidStock.count(fluid), inboundFluid(fluid), expected, availableFluid(fluid));
    }

    /**
     * Millibuckets of {@code fluid} that a transport job is carrying into a fluid bay right now, inside filled
     * containers (M31): the capacity reserved at a bay, times what each reserved container holds. A walk over the
     * reservation ledger, which holds the jobs of one crane, and asked only for a fluid a rule governs.
     */
    long inboundFluid(FluidKey fluid) {
        return inboundFluid(fluid, dispatch.reservations().reservations()) + tankTripsInbound(fluid, null);
    }

    /**
     * Millibuckets of {@code fluid} the tracked tank trips are bringing into a fluid bay (issue #77): every intake collect
     * and output reclaim (planned: its ceiling; picked: what it holds), and every pour or delivery a reroute pointed at a
     * bay after its pump. Fluid jobs reserve nothing in the ledger, so without this a stock keeper's maximum would be
     * overshot by fluid in the cranes. Only into {@code rack} when it is given.
     */
    private long tankTripsInbound(FluidKey fluid, @Nullable RackPosition rack) {
        long inbound = 0L;
        for (TransportJob<ItemKey, RackPosition> job : dispatch.trackedJobs()) {
            if (!job.type().carriesFluid() || job.targetKind() != LocationKind.STORAGE)
                continue;
            boolean intoBay = switch (job.type()) {
                case TANK_COLLECT, TANK_RECLAIM -> true;
                case POUR, TANK_DELIVER -> job.picked();
                default -> false;
            };
            if (!intoBay || rack != null && !job.target().equals(rack) || !takesFluidContainers(job.target()))
                continue;
            Optional<FluidContainers.Contents> contents = FluidContainers.contents(job.key());
            if (contents.isPresent() && contents.get().fluid().equals(fluid))
                inbound += job.picked() ? job.heldAmount() : job.plannedAmount();
        }
        return inbound;
    }

    /**
     * Millibuckets of {@code fluid} a stock keeper's maximum still lets into the bays (issue #77, ADR-094): the rule's
     * headroom over what the bays hold and what is on its way into one ({@link #inboundFluid}), {@link Long#MAX_VALUE}
     * for a fluid no maximum caps. What bounds an intake collect trip; a reclaim is never held to it.
     */
    public long fluidKeeperHeadroom(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        if (fluidStockRules().isEmpty())
            return Long.MAX_VALUE;
        Optional<StockRule<FluidKey>> rule = fluidStockRules().ruleFor(fluid);
        if (rule.isEmpty() || !rule.get().hasMaximum())
            return Long.MAX_VALUE;
        // Explicitly 0 expected, not fluidStockLevelsOf's open fluid orders (ADR-097, P12): this bounds a collect trip
        // of fluid that is already made, and an open order's fluid standing at an intake is that very fluid; counting
        // it as an allowance or as a debit here would let the maximum be overshot or hold the trip back.
        return Math.max(0L, rule.get().headroom(fluidStock.count(fluid), inboundFluid(fluid), 0L));
    }

    /** {@link #inboundFluid(FluidKey)} over {@code reservations}, which may be those of one location. */
    private long inboundFluid(FluidKey fluid, List<Reservation<ItemKey, RackPosition>> reservations) {
        long inbound = 0L;
        for (Reservation<ItemKey, RackPosition> reservation : reservations) {
            if (reservation.kind() != Reservation.Kind.CAPACITY || !takesFluidContainers(reservation.location()))
                continue;
            Optional<FluidContainers.Contents> contents = FluidContainers.contents(reservation.key());
            if (contents.isPresent() && contents.get().fluid().equals(fluid))
                inbound += (long) reservation.amount() * contents.get().millibuckets();
        }
        return inbound;
    }

    /**
     * Millibuckets of the fluid carried by {@code containerKey} that the fluid bay at {@code rack} holds, or is being
     * brought by a crane inside filled containers: what the planner counts as the bay's holding when it ranks a place to
     * store that container (issue #60, ADR-088 D1). 0 for every location that is no fluid bay, and for an item that
     * carries no fluid.
     * <p>
     * The amount on its way counts by <b>fluid</b> and not by container key (issue #51's rule for several cranes), so a
     * second crane joins the bay a first one is still driving to. The first test is one map read, so a location that is
     * no fluid bay costs nothing more; the reservations are walked for a bay only.
     */
    public long fluidHeldFor(RackPosition rack, ItemKey containerKey) {
        if (!takesFluidContainers(rack))
            return 0L;
        Optional<FluidContainers.Contents> contents = FluidContainers.contents(containerKey);
        if (contents.isEmpty())
            return 0L;
        FluidKey fluid = contents.get().fluid();
        return fluidStock.countAt(fluid, rack) + inboundFluid(fluid, dispatch.reservations().reservationsAt(rack))
                + tankTripsInbound(fluid, rack);
    }

    /**
     * Server: whether something is still waiting for the filled container {@code key} <b>as an item</b>, so the crane
     * must not pour it into a fluid bay (ADR-089 amendment; the rule over these numbers is {@link AwaitedItems}): an open
     * production order whose result it is, an open request or an order's item ingredient the shelves cannot cover, or a
     * stock keeper minimum of the item that is not met. False for everything that carries no fluid.
     * <p>
     * Derived from the saved orders, requests and rules and the cranes' jobs on every question, never saved. One pass
     * over the orders, the request queue and the reservation ledger, asked once per key per planner input and only when
     * a fluid bay is a candidate, and once at a drop into a bay.
     */
    public boolean awaitsAsItem(ItemKey key) {
        Objects.requireNonNull(key, "key");
        if (level == null || level.isClientSide || !FluidContainers.carriesFluid(key))
            return false;
        long held = RelocationStock.counted(stock.count(key), dispatch.relocatingInFlight(key));
        // The terms of availableStock without its clamp: what the shelves can hand out, and what is promised of it.
        long free = held - dispatch.reservations().reservedStockNotBackingRequests(key);
        long promised = Math.max(0L, requests.remainingOf(key) + productionOrders.outstandingIngredient(key)
                - dispatch.reservations().inTransitBackingRequests(key));
        long minimum = stockRules().ruleFor(key).filter(StockRule::hasMinimum).map(StockRule::minimum).orElse(0L);
        return AwaitedItems.owed(productionOrders.outstandingResult(key), promised, free, minimum, held,
                dispatch.boundForShelves(key, true), dispatch.boundForShelves(key, false)) > 0L;
    }

    /**
     * Millibuckets of {@code fluid} the given taker may still be promised (M31): {@link #availableFluid} for a
     * {@link StockAccess#PLAYER}, and what is left above a governing fluid rule's reserve for
     * {@link StockAccess#AUTOMATION} — {@link #availableTo} for fluid, with M15's meaning unchanged.
     */
    public long availableFluidTo(StockAccess access, FluidKey fluid) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(fluid, "fluid");
        return fluidStockRules().availableTo(access, fluid, availableFluid(fluid));
    }

    /**
     * How many containers of {@code containerKey} a fluid bay may still take under a governing fluid rule's maximum
     * (M31, issue #21, ADR-073): the rule's headroom over what the bays hold and what is on its way into one, in whole
     * containers. {@link Integer#MAX_VALUE} for an item that carries no fluid and for a fluid no rule caps, at the cost
     * of one map lookup.
     * <p>
     * This is what bounds the crane's store into a bay: a bay at the cap answers 0, so a filled container is shelved as
     * an item instead (M30's "a full bay stores the container as an item"). A pipe at a bay's back is not held to it —
     * that is the player's own plumbing, the bulk path, and nothing the crane decides.
     */
    public int fluidContainerHeadroom(ItemKey containerKey) {
        Objects.requireNonNull(containerKey, "containerKey");
        if (fluidStockRules().isEmpty())
            return Integer.MAX_VALUE;
        Optional<FluidContainers.Contents> contents = FluidContainers.contents(containerKey);
        if (contents.isEmpty() || contents.get().millibuckets() <= 0)
            return Integer.MAX_VALUE;
        FluidKey fluid = contents.get().fluid();
        Optional<StockRule<FluidKey>> rule = fluidStockRules().ruleFor(fluid);
        if (rule.isEmpty() || !rule.get().hasMaximum())
            return Integer.MAX_VALUE;
        long room = rule.get().headroom(fluidStock.count(fluid), inboundFluid(fluid), 0L);
        return (int) Math.min(Integer.MAX_VALUE, room / contents.get().millibuckets());
    }

    /**
     * What this warehouse knows about one item right now, as a stock rule is judged against it (M15): what the racks
     * hold, what a transport job is carrying in, what an open production order is still expected to bring back, and
     * what a new request may still claim.
     * <p>
     * Four counter reads, one of them a pass over the request queue ({@link #availableStock}). Asked per rule of a
     * keeper that is being looked at or whose screen is open, never per candidate of a planning run.
     */
    public StockLevels stockLevelsOf(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return new StockLevels(stock.count(key), inbound(key), productionOrders.outstandingResult(key),
                availableStock(key));
    }

    /**
     * {@link #stockLevelsOf(ItemKey)} for a caller that has already collected what the open requests owe
     * ({@link #remainingRequestedByKey()}), i.e. one that asks about many keys in the same pass — a terminal's stock
     * snapshot, or this controller's own rule tick.
     * <p>
     * That turns the one expensive term into a map lookup: every other counter is O(1) or bounded by the open
     * production orders, so asking for a whole aisle's rules costs one pass over the queue instead of one per key.
     *
     * @param openRequestRemaining what the open requests for {@code key} still wait for, 0 when none do
     */
    public StockLevels stockLevelsOf(ItemKey key, long openRequestRemaining) {
        Objects.requireNonNull(key, "key");
        long promised = Math.max(0L, openRequestRemaining) + productionOrders.outstandingIngredient(key);
        // The relocated items counted back in exactly as in availableStock (issue #46): a rule tick or a terminal row
        // that read the plain index would see one trip less while a Warehouse Optimizer is moving the item.
        return new StockLevels(stock.count(key), inbound(key), productionOrders.outstandingResult(key),
                dispatch.reservations().availableStock(key,
                        RelocationStock.counted(stock.count(key), dispatch.relocatingInFlight(key)), promised));
    }

    /**
     * What transport jobs are bringing in of {@code key}: the room reserved for it, without the room of the Warehouse
     * Optimizer's trips that have not picked yet (issue #46, ADR-079), whose items the index still counts at their
     * source ({@link RelocationStock#inbound}). Racks plus this is what the warehouse will hold, with every trip
     * counted once: the figure a stock rule's maximum, a keeper's levels and a production click's room are measured
     * with.
     */
    private long inbound(ItemKey key) {
        return RelocationStock.inbound(dispatch.reservations().reservedCapacityFor(key),
                dispatch.relocatingPlanned(key));
    }

    /**
     * What the aisle's rule set says about the rule the warehouse stock keeper at {@code keeperPos} holds at
     * {@code ruleIndex} of its own configured rules (empty rows skipped) — the one answer a keeper's screen, its lamp
     * and its goggles all read.
     * <p>
     * It is answered <b>here</b> and not in the keeper, because only this copy knows the whole aisle: whether an
     * earlier rule already governs the same item ({@link StockRuleStatus#SHADOWED}) and whether the rule is beyond
     * {@code maxStockRules} ({@link StockRuleStatus#INERT}). A keeper this controller does not hold rules for answers
     * {@link StockRuleStatus#NO_WAREHOUSE}.
     */
    public StockRuleStatus stockRuleStatus(BlockPos keeperPos, int ruleIndex) {
        Objects.requireNonNull(keeperPos, "keeperPos");
        if (ruleIndex < 0)
            return StockRuleStatus.NO_WAREHOUSE;
        List<StockRuleStatus> statuses = stockRuleStatuses(keeperPos);
        return ruleIndex < statuses.size() ? statuses.get(ruleIndex) : StockRuleStatus.NO_WAREHOUSE;
    }

    /**
     * What the aisle's rule set says about <b>all</b> the rules of the keeper at {@code keeperPos}, in that keeper's own
     * row order (empty rows skipped) — one answer for its lamp, its comparator, its goggles and its screen.
     * <p>
     * This is the batched form, and the one every caller should use: it resolves the keeper's rack and its offset once
     * instead of per rule, and it reads the aisle's evaluation, which is computed <b>once per tick</b> and costs one
     * pass over the request queue for the whole aisle ({@link #stockRuleEvaluations()}). Asking per rule walked that
     * queue again for every single rule (M15 review fix).
     * <p>
     * A keeper this controller holds no rules for answers an empty list, which its caller reports as
     * {@link StockRuleStatus#NO_WAREHOUSE}: only this copy knows the whole aisle, i.e. whether an earlier rule already
     * governs the same item ({@link StockRuleStatus#SHADOWED}) and whether a rule is beyond {@code maxStockRules}
     * ({@link StockRuleStatus#INERT}).
     */
    public List<StockRuleStatus> stockRuleStatuses(BlockPos keeperPos) {
        Objects.requireNonNull(keeperPos, "keeperPos");
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        Optional<RackPosition> rack = rackAt(keeperPos);
        if (rack.isEmpty())
            return List.of();
        OptionalInt offset = stockRules.offsetOf(rack.get());
        if (offset.isEmpty())
            return List.of();
        int start = offset.getAsInt();
        int count = stockRules.ruleCountAt(rack.get());
        List<StockRuleEvaluation<ItemKey>> evaluations = stockRuleEvaluations();
        List<StockRuleStatus> statuses = new ArrayList<>(count);
        for (int index = start; index < start + count; index++)
            // Beyond the flattened set only when StockRules truncated it at its hard bound, which is the same "applies
            // nothing until the cap is raised" the rule cap produces. The displayed status, not the counted one: this
            // is what a player is shown, so a paused rule says "paused" here (M15 part 2).
            statuses.add(index < evaluations.size() ? evaluations.get(index).displayStatus() : StockRuleStatus.INERT);
        return List.copyOf(statuses);
    }

    /**
     * Server: whether the rule the warehouse stock keeper at {@code keeperPos} holds at {@code ruleIndex} of its own
     * configured rules is the one that <b>governs</b> {@code key} in this aisle (M15 part 2, issue #3).
     * <p>
     * This is the question a keeper asks before it lets an edit lift a rule's safety stop: a pause is held per item, and
     * only the row that really applies the numbers for that item may re-arm an automatic order into the machine that
     * swallowed a batch (M15 review fix).
     * <p>
     * It is answered from the rule set alone — no levels, no evaluation, nothing cached — because it is asked in the
     * middle of an edit, and building the per-tick evaluation there would freeze levels that the same tick still
     * changes.
     */
    public boolean stockRuleGoverns(BlockPos keeperPos, int ruleIndex, ItemKey key) {
        Objects.requireNonNull(keeperPos, "keeperPos");
        Objects.requireNonNull(key, "key");
        if (level == null || level.isClientSide || layout == null || ruleIndex < 0)
            return false;
        Optional<RackPosition> rack = rackAt(keeperPos);
        if (rack.isEmpty())
            return false;
        OptionalInt offset = stockRules.offsetOf(rack.get());
        if (offset.isEmpty() || ruleIndex >= stockRules.ruleCountAt(rack.get()))
            return false;
        OptionalInt governing = stockRules.rules().governingIndexOf(key);
        return governing.isPresent() && governing.getAsInt() == offset.getAsInt() + ruleIndex;
    }

    /**
     * Server: {@link #stockRuleGoverns} for a <b>FLUID row</b> (issue #83, D8): whether the rule the keeper at
     * {@code keeperPos} holds at {@code ruleIndex} is the fluid rule that governs {@code fluid} in this aisle. A FLUID
     * row stands in the item rules as a placeholder that governs nothing, so its own question is asked of the fluid
     * rules. Answered from the rule set alone, like its item sibling.
     */
    public boolean fluidRuleGoverns(BlockPos keeperPos, int ruleIndex, FluidKey fluid) {
        Objects.requireNonNull(keeperPos, "keeperPos");
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null || ruleIndex < 0)
            return false;
        Optional<RackPosition> rack = rackAt(keeperPos);
        if (rack.isEmpty())
            return false;
        OptionalInt offset = stockRules.offsetOf(rack.get());
        if (offset.isEmpty() || ruleIndex >= stockRules.ruleCountAt(rack.get()))
            return false;
        OptionalInt fluidIndex = stockRules.fluidIndexAt(offset.getAsInt() + ruleIndex);
        OptionalInt governing = stockRules.fluidRules().governingIndexOf(fluid);
        return fluidIndex.isPresent() && governing.isPresent() && fluidIndex.getAsInt() == governing.getAsInt();
    }

    /**
     * Every rule of this aisle with its status and the levels it was judged against — <b>one</b> evaluation per tick,
     * reused by the rule tick, every keeper's lamp and comparator, its goggles and its open screen.
     * <p>
     * The one expensive term is what the open requests owe, which {@link #remainingRequestedByKey()} collects in a
     * single pass over the queue; everything else is O(1) per governing rule, and a shadowed, inert or unfinished rule
     * is never measured at all ({@code StockRules#evaluate}). Judging the same rule set several times in one tick — once
     * for the counts and once per keeper — walked that queue once per rule instead (M15 review fix).
     * <p>
     * The cache is scoped to the current game tick and is display state only: what gates item movement asks
     * {@link #storeHeadroom} and {@link #availableTo} directly, which always read the live counters.
     */
    private List<StockRuleEvaluation<ItemKey>> stockRuleEvaluations() {
        if (level == null || level.isClientSide)
            return List.of();
        refreshRuleEvaluations();
        return ruleEvaluations;
    }

    /**
     * The aisle's <b>item</b> rules with the restock overlay, before the fluid and package rows are merged in (issue #83,
     * B1): the list the restock pass reads. A FLUID or PACKAGES row stands here as the empty placeholder
     * {@link AisleStockRules} keeps in its place, which governs nothing, so its mB numbers are never read as items.
     * Same per-tick cache as {@link #stockRuleEvaluations()}.
     */
    private List<StockRuleEvaluation<ItemKey>> itemStockRuleEvaluations() {
        if (level == null || level.isClientSide)
            return List.of();
        refreshRuleEvaluations();
        return itemRuleEvaluations;
    }

    /** The aisle's fluid rules judged in millibuckets, in fluid-rule order; same per-tick cache (issue #83). */
    private List<StockRuleEvaluation<FluidKey>> fluidStockRuleEvaluations() {
        if (level == null || level.isClientSide)
            return List.of();
        refreshRuleEvaluations();
        return fluidRuleEvaluations;
    }

    private void refreshRuleEvaluations() {
        long now = level.getGameTime();
        StockRules<ItemKey> rules = stockRules.rules();
        // The rule set and the restock outcomes are compared by identity, not by value: every refresh that really
        // changed something builds a new one, so an edit — or an order started in this very tick — is never answered
        // out of the cache. Item and fluid outcomes alike (issue #83).
        if (ruleEvaluationTick == now && ruleEvaluationOf == rules && ruleEvaluationRestock == restockOutcomes
                && ruleEvaluationFluidRestock == fluidRestockOutcomes)
            return;
        Map<ItemKey, Long> promised = itemPromisedByKey();
        List<StockRuleEvaluation<ItemKey>> evaluated =
                rules.evaluate(key -> stockLevelsOf(key, promised.getOrDefault(key, 0L)));
        if (!restockOutcomes.isEmpty()) {
            List<StockRuleEvaluation<ItemKey>> overlaid = new ArrayList<>(evaluated.size());
            // Only onto a rule that really governs its item: the outcomes are keyed by item, and PAUSED outranks every
            // other status, so a shadowed or inert duplicate row for a paused item would hide its own "an earlier rule
            // already governs this" warning and offer a resume click for the other row's pause (M15 review fix).
            for (StockRuleEvaluation<ItemKey> evaluation : evaluated)
                overlaid.add(evaluation.withRestock(evaluation.governs()
                        ? restockOutcomes.getOrDefault(evaluation.key(), RestockOutcome.NOT_GOVERNING)
                        : RestockOutcome.NOT_GOVERNING));
            evaluated = List.copyOf(overlaid);
        }
        itemRuleEvaluations = evaluated;
        StockRules<FluidKey> fluids = stockRules.fluidRules();
        fluidRuleEvaluations = fluids.isEmpty() ? List.of() : fluids.evaluate(this::fluidStockLevelsOf);
        evaluated = withFluidEvaluations(evaluated, fluidRuleEvaluations);
        evaluated = withPackageEvaluations(evaluated);
        ruleEvaluations = evaluated;
        ruleEvaluationTick = now;
        ruleEvaluationOf = rules;
        ruleEvaluationRestock = restockOutcomes;
        ruleEvaluationFluidRestock = fluidRestockOutcomes;
    }

    /**
     * {@code evaluated} with every <b>fluid row</b> judged as the fluid rule it is (M31, issue #21, ADR-073): the item
     * set holds such a row as an empty placeholder ({@link AisleStockRules}), which reads "no limit set"; here it is
     * replaced, at the same aisle index, by the fluid rule's status and its levels in millibuckets — with the row's own
     * ghost item and numbers, so a keeper's screen, lamp, comparator and goggles read a fluid row exactly like an item
     * row. What restocking last decided about the fluid row ({@link #fluidRestockOutcomes}, issue #83) is overlaid on
     * a fluid rule that governs; the item outcome of its filled container never is, so an ITEMS row and a FLUID row on
     * the same container keep their own. An aisle without fluid rows gets {@code evaluated} back untouched.
     *
     * @param judged the fluid rules' evaluation, in fluid-rule order
     */
    private List<StockRuleEvaluation<ItemKey>> withFluidEvaluations(List<StockRuleEvaluation<ItemKey>> evaluated,
            List<StockRuleEvaluation<FluidKey>> judged) {
        if (judged.isEmpty())
            return evaluated;
        List<StockRuleEvaluation<ItemKey>> merged = new ArrayList<>(evaluated);
        for (int index = 0; index < merged.size(); index++) {
            OptionalInt fluidIndex = stockRules.fluidIndexAt(index);
            Optional<KeeperRule> row = stockRules.configuredAt(index);
            if (fluidIndex.isEmpty() || row.isEmpty() || fluidIndex.getAsInt() >= judged.size())
                continue;
            StockRuleEvaluation<FluidKey> fluid = judged.get(fluidIndex.getAsInt());
            merged.set(index, new StockRuleEvaluation<>(index, row.get().rule(), fluid.status(), fluid.levels())
                    .withRestock(fluid.governs()
                            ? fluidRestockOutcomes.getOrDefault(fluid.key(), RestockOutcome.NOT_GOVERNING)
                            : RestockOutcome.NOT_GOVERNING));
        }
        return List.copyOf(merged);
    }

    /**
     * The evaluations of the rules the keeper at {@code keeperPos} holds, in that keeper's own row order (empty rows
     * skipped) — one answer for its lamp, its comparator, its goggles and its screen.
     * <p>
     * This is the batched form and the one every caller should use: it resolves the keeper's rack and its offset once
     * instead of per rule, and it reads the aisle's evaluation, which is computed <b>once per tick</b> for the whole
     * aisle ({@link #stockRuleEvaluations()}). An evaluation carries the rule, its unrefined status (what the rule
     * <i>counts as</i>), the levels it was judged against and what restocking is doing about it, so a caller needs no
     * second lookup for any of them.
     * <p>
     * A keeper this controller holds no rules for answers an empty list, which its caller reports as
     * {@link StockRuleStatus#NO_WAREHOUSE}: only this copy knows the whole aisle.
     */
    public List<StockRuleEvaluation<ItemKey>> stockRuleViewsAt(BlockPos keeperPos) {
        Objects.requireNonNull(keeperPos, "keeperPos");
        if (level == null || level.isClientSide || layout == null)
            return List.of();
        Optional<RackPosition> rack = rackAt(keeperPos);
        if (rack.isEmpty())
            return List.of();
        OptionalInt offset = stockRules.offsetOf(rack.get());
        if (offset.isEmpty())
            return List.of();
        int start = offset.getAsInt();
        int count = stockRules.ruleCountAt(rack.get());
        List<StockRuleEvaluation<ItemKey>> evaluations = stockRuleEvaluations();
        List<StockRuleEvaluation<ItemKey>> views = new ArrayList<>(count);
        for (int index = start; index < start + count && index < evaluations.size(); index++)
            views.add(evaluations.get(index));
        return List.copyOf(views);
    }

    /**
     * Server: the warehouse stock keeper at {@code rack} was loaded, edited or removed
     * ({@link WarehouseRegistry#stockRulesChanged}). Its rules are re-read <b>at once</b> rather than on the next
     * tick, so the plan and the request that follow in the same tick already obey the new rule.
     */
    void onStockRulesChanged(RackPosition rack) {
        boolean changed = readStockRulesAt(rack);
        // A rule a player deleted takes its pause with it, which is one of the two ways to resume (M15 part 2).
        boolean pruned = pruneStockPauses();
        // ... and a pause that is gone must take its lamp with it in the same tick (M20 review fix). Waiting for the next
        // rule pass left a station burning for a stop nothing backed up, and a save inside that window made it permanent.
        if (pruned)
            refreshProductionStops();
        if (changed || pruned)
            setChanged();
    }

    /**
     * Re-reads every keeper of the aisle and drops the copies of racks that no longer hold an aligned keeper. Runs on
     * the first tick after a load and on every re-link check ({@code geometryRefreshTicks}), always as a backstop for a
     * keeper that was edited while this controller was unloaded.
     * <p>
     * The racks it visits are the ones this copy already holds rules for <b>plus</b> the aisle's keeper records, and
     * every one of them is judged by {@link #readStockRulesAt}, i.e. by what really stands there. A rack is therefore
     * only ever dropped on the evidence of a loaded block, never because a membership record happens to be missing:
     * after an aisle was replaced the records are gone for a moment, and reading that as "no rule" would store past a
     * maximum and hand out a reserve, which nothing can undo (M15 review fix).
     */
    private void refreshAllStockRules() {
        if (layout == null)
            return;
        boolean changed = stockRules.setCap(WareworksConfig.maxStockRules());
        Set<RackPosition> racks = new TreeSet<>(RackPosition.ORDER);
        racks.addAll(stockRules.keepers());
        // Only when the aisle really has keepers: records(KEEPER) walks the whole member map, and a warehouse without
        // keepers must pay nothing for the question.
        if (membership.keeperCount() > 0) {
            for (LocationRecord record : membership.records(LocationKind.KEEPER))
                racks.add(record.position());
        }
        for (RackPosition rack : racks)
            changed |= readStockRulesAt(rack);
        changed |= pruneStockPauses();
        if (changed)
            setChanged();
    }

    /**
     * Reads the rules of one keeper into the copy.
     * <p>
     * A position whose chunk is <b>not loaded</b> keeps the rules it was last read with — that is the whole point of
     * saving the copy with the controller: a maximum must keep capping and a reserve must keep holding back while the
     * keeper sleeps. A position that <b>is</b> loaded and holds no keeper facing this aisle any more loses its rules,
     * because then the keeper really is gone as far as this warehouse is concerned. The alignment test is the same one
     * {@link #isRequestDestination} uses, so a keeper a player turned away from the aisle stops governing at once
     * instead of being put back by the next edit or chunk load (M15 review fix).
     *
     * @return whether the aisle's rule set changed
     */
    private boolean readStockRulesAt(RackPosition rack) {
        if (level == null || level.isClientSide || layout == null)
            return false;
        Optional<BranchLayout> branch = layout.branchOf(rack);
        if (branch.isEmpty())
            // The aisle this rule was read on is gone, so the label names no block. Judging it by what a shorter
            // warehouse would point at would clear an unrelated keeper's lamp - or, since branch(i) bounds-checks
            // where rackPos did not, throw straight out of this block entity's tick (M21 review fix). The keeper
            // itself, if it is still standing, was quietened when its aisle went away, by the very pass that took it
            // (quietenKeepersOutside) - the last moment a layout that still named its block was in hand.
            return stockRules.remove(rack);
        BlockPos pos = branch.get().rackPos(rack);
        if (!level.isLoaded(pos))
            return false;
        if (level.getBlockEntity(pos) instanceof WarehouseStockKeeperBlockEntity keeper && !keeper.isRemoved()
                && keeper.isAlignedWith(branch.get(), rack.side()))
            return stockRules.set(rack, keeper.rules().keeperRules());
        return dropStockRulesAt(rack);
    }

    /**
     * Forgets the rules of the keeper at {@code rack} and, while that block is loaded, lets it stop calling for items:
     * a keeper this warehouse no longer reads must not keep a comparator running for a rule nothing enforces
     * ({@link WarehouseStockKeeperBlockEntity#clearRuleState}, M15 review fix).
     *
     * @return whether the aisle's rule set changed
     */
    private boolean dropStockRulesAt(RackPosition rack) {
        boolean changed = stockRules.remove(rack);
        clearKeeperRuleState(layout, rack);
        return changed;
    }

    /**
     * Lets the keeper at {@code rack} of {@code current} drop its lamp and its comparator value, if that block is loaded
     * and really is a keeper. The layout is passed in because the caller may be the very code that is <b>taking it
     * away</b>: a rack position means a world position only through the layout it belongs to.
     * <p>
     * Never called from {@code invalidate()} or from a load: a chunk unload leaves a keeper exactly as it was
     * (ADR-013), and only a real loss of the warehouse quietens it.
     */
    private void clearKeeperRuleState(@Nullable WarehouseLayout current, RackPosition rack) {
        if (level == null || level.isClientSide || current == null)
            return;
        // A label whose aisle this warehouse does not have names no block, and the keeper it meant is not the one a
        // shorter warehouse would point at (M21 review fix).
        Optional<BlockPos> pos = current.worldPosOf(rack);
        if (pos.isPresent() && level.isLoaded(pos.get())
                && level.getBlockEntity(pos.get()) instanceof WarehouseStockKeeperBlockEntity keeper
                && !keeper.isRemoved())
            keeper.clearRuleState();
    }

    /**
     * Every keeper this controller holds rules for in {@code current} stops signalling, because that aisle is gone or
     * because this controller is — the counterpart of the rule tick, which is what switched those states on.
     */
    private void clearAllKeeperRuleStates(@Nullable WarehouseLayout current) {
        for (RackPosition rack : List.copyOf(stockRules.keepers()))
            clearKeeperRuleState(current, rack);
    }

    /**
     * Server: judges the rules of every loaded keeper of this aisle and lets it take its lamp state and its
     * comparator value from the result ({@code WarehouseStockKeeperBlockEntity#refreshRuleState}).
     * <p>
     * Runs every {@code stockRuleIntervalTicks} and costs <b>one</b> evaluation of the aisle's rule set
     * ({@link #stockRuleEvaluations()}) plus one block entity lookup per keeper — bounded by the number of rules and
     * keepers, never by the size of the aisle: the keepers are taken from the rule copy's own index, so the aisle's
     * member map is not walked at all. It writes a block state only when a lamp really changed and pushes a neighbour
     * update only when the comparator value really changed, so a crane delivering a stack of 64 produces one update
     * rather than 64. Enforcement does not depend on it: the maximum and the reserve are applied where a job is planned
     * and where a request is made.
     */
    private void tickStockKeepers(long now) {
        if (now < nextStockRuleTick)
            return;
        nextStockRuleTick = now + Math.max(1, WareworksConfig.stockRuleIntervalTicks());
        if (layout == null)
            return;
        refreshStockRuleCounts();
        tickRestocking(now);
        tickFluidOutputMakes(now);
        for (RackPosition rack : List.copyOf(stockRules.keepers())) {
            BlockPos pos = layout.rackPos(rack);
            if (!level.isLoaded(pos))
                continue;
            if (level.getBlockEntity(pos) instanceof WarehouseStockKeeperBlockEntity keeper && !keeper.isRemoved())
                keeper.refreshRuleState(this);
        }
        refreshProductionStops();
    }

    // --- home point ----------------------------------------------------------------------------------------------

    /**
     * The rack position of the home point this warehouse's crane really waits at, or empty while the <b>dock</b> is
     * home (M21, issue #1, ADR-034, {@code docs/stacker-crane.md} §4.7).
     * <p>
     * A warehouse has one crane, so it has one home: the <b>first</b> of its home points in
     * {@link RackPosition#ORDER}, which is the same one on every tick and after every restart. Everything else is
     * empty here and reported on the block instead — a second home point ({@link HomePointStatus#SECOND}), one the
     * crane cannot drive to ({@link HomePointStatus#UNREACHABLE}), a warehouse of one aisle
     * ({@link HomePointStatus#SINGLE_AISLE}) and a server that switched returning home off
     * ({@link HomePointStatus#SWITCHED_OFF}). In every one of those cases the dock is home, which is where a crane has
     * always started.
     */
    public Optional<RackPosition> homePoint() {
        return servingHomePoint;
    }

    /**
     * The number of the crane that waits at the home point at {@code pos}, for a warehouse with several cranes (issue
     * #14, ADR-075 §8.4): "Crane 2 waits here". 0 when no crane is paired with it, and for every warehouse of one
     * crane. Pairs the home points again, which is cheap and asked only while a player looks at one.
     */
    public int homePointCraneAt(BlockPos pos) {
        WarehouseLayout current = layout;
        if (current == null || level == null || level.isClientSide || !traffic.active())
            return 0;
        Optional<RackPosition> rack = rackAt(pos);
        if (rack.isEmpty())
            return 0;
        for (Map.Entry<Integer, RackPosition> paired : homePointsOfCranes(current).serving().entrySet()) {
            if (paired.getValue().equals(rack.get()))
                return paired.getKey();
        }
        return 0;
    }

    /**
     * What this warehouse does with the home point at {@code pos} — the sentence its goggles show
     * ({@link HomePointStatus}). {@link HomePointStatus#NO_WAREHOUSE} when this controller has no aligned home point
     * there at all, which is also what a controller without a warehouse answers.
     */
    public HomePointStatus homePointStatusAt(BlockPos pos) {
        WarehouseLayout current = layout;
        if (current == null || level == null || level.isClientSide)
            return HomePointStatus.NO_WAREHOUSE;
        Optional<RackPosition> rack = rackAt(pos);
        if (rack.isEmpty() || membership.kindAt(rack.get()).orElse(null) != LocationKind.HOME)
            return HomePointStatus.NO_WAREHOUSE;
        if (traffic.active())
            return homePointsOfCranes(current).statusOf(rack.get());
        List<LocationRecord> homes = membership.records(LocationKind.HOME);
        RackPosition first = homes.isEmpty() ? null : homes.getFirst().position();
        return statusOfHomePoint(current, rack.get(), first, first != null && craneCanDriveTo(current, first));
    }

    /**
     * Decides which home point this warehouse's crane uses, hands it to the dock and lets every home point show what
     * it is doing.
     * <p>
     * Runs on the first tick after a load, on every re-link check ({@code geometryRefreshTicks}) and whenever a home
     * point joins or leaves — never per tick. It costs one route question plus one block entity lookup per home point,
     * and a warehouse without any home point pays a single counter read ({@link AisleMembership#homePointCount}).
     * <p>
     * <b>Switching a lamp off is tracked by world position</b> ({@link #writtenHomePoints}), because that is the one
     * thing that still means the right block after a player has broken the aisle a rack position was named on.
     */
    private void refreshHomePoints() {
        if (level == null || level.isClientSide)
            return;
        WarehouseLayout current = layout;
        if (current != null && traffic.active()) {
            refreshHomePointsOfCranes(current);
            return;
        }
        List<LocationRecord> homes = current == null || membership.homePointCount() == 0 ? List.<LocationRecord>of()
                : membership.records(LocationKind.HOME);
        RackPosition first = homes.isEmpty() ? null : homes.getFirst().position();
        boolean reachable = current != null && first != null && craneCanDriveTo(current, first);
        // Only a home point that is really used is handed over, and that is exactly the one whose own status says so:
        // an unreachable one is reported rather than obeyed, a warehouse of one aisle waits where it is, and a server
        // may have switched the whole thing off. Falling through to the SECOND home point in any of those cases would
        // make "at most one per crane" depend on the rails.
        HomePointStatus firstStatus = current == null || first == null ? null
                : statusOfHomePoint(current, first, first, reachable);
        servingHomePoint = firstStatus == HomePointStatus.SERVING ? Optional.of(first) : Optional.empty();
        linkedDockEntity().ifPresent(dock -> dock.setHomePoint(servingHomePoint.orElse(null)));
        Set<BlockPos> written = new HashSet<>();
        if (current != null) {
            for (LocationRecord record : homes) {
                Optional<BlockPos> pos = current.worldPosOf(record.position());
                if (pos.isEmpty())
                    continue;
                // Tracked even while its chunk sleeps, so a home point that leaves the warehouse in the meantime is
                // still switched off when it comes back into a controller that never wrote to it.
                written.add(pos.get().immutable());
                homePointAt(pos.get()).ifPresent(home -> home.applyStatus(
                        statusOfHomePoint(current, record.position(), first, reachable)));
            }
        }
        for (BlockPos pos : writtenHomePoints) {
            if (!written.contains(pos))
                homePointAt(pos).ifPresent(WarehouseHomePointBlockEntity::clearStatus);
        }
        writtenHomePoints.clear();
        writtenHomePoints.addAll(written);
    }

    /**
     * Which home point each crane of a warehouse with several parks at, and what every home point is doing
     * ({@link HomeAssignment}, issue #14, ADR-075 §8.4).
     */
    private record CraneHomes(Map<Integer, RackPosition> serving, Map<RackPosition, HomePointStatus> statuses) {
        HomePointStatus statusOf(RackPosition rack) {
            return statuses.getOrDefault(rack, HomePointStatus.SECOND);
        }
    }

    /**
     * Pairs the home points of a warehouse with several cranes with its cranes: every (crane, home point) pair the
     * rails join, nearest first by route blocks from the crane's dock, then by crane number and
     * {@link RackPosition#ORDER}, each crane and each home point at most once. A home point no crane can drive to is
     * unreachable; one left over is a second home point, which here means the warehouse has more home points than
     * cranes. Event driven like the one-crane rule, never per tick.
     */
    private CraneHomes homePointsOfCranes(WarehouseLayout current) {
        List<RackPosition> points = new ArrayList<>();
        if (membership.homePointCount() > 0) {
            for (LocationRecord record : membership.records(LocationKind.HOME))
                points.add(record.position());
        }
        List<HomeAssignment.Dock> docks = new ArrayList<>();
        for (CraneMember member : traffic.members()) {
            if (!member.stranded() && !leavingDocks.contains(member.dock()))
                docks.add(new HomeAssignment.Dock(member.number(), member.siteBranch(), member.siteX()));
        }
        double penalty = WareworksConfig.turnPenaltyBlocks();
        HomeAssignment.Result result = HomeAssignment.assign(docks, points, current.routes(), penalty);
        boolean switchedOff = WareworksConfig.returnHomeIdleTicks() <= HomeReturn.OFF;
        Map<RackPosition, HomePointStatus> statuses = new HashMap<>();
        for (RackPosition point : points) {
            boolean reachable = false;
            for (HomeAssignment.Dock dock : docks)
                reachable |= current.routes().canDrive(dock.branch(), dock.x(), point.branch(), point.x());
            HomePointStatus status;
            if (!result.homes().containsValue(point))
                status = reachable ? HomePointStatus.SECOND : HomePointStatus.UNREACHABLE;
            else
                status = switchedOff ? HomePointStatus.SWITCHED_OFF : HomePointStatus.SERVING;
            statuses.put(point, status);
        }
        return new CraneHomes(switchedOff ? Map.of() : result.homes(), statuses);
    }

    /**
     * {@link #refreshHomePoints} for a warehouse with several cranes: each crane is handed the home point paired with
     * it (none: its dock is home), the ledger learns where each one parks first when it moves aside, and every home
     * point shows what it is doing.
     */
    private void refreshHomePointsOfCranes(WarehouseLayout current) {
        CraneHomes homes = homePointsOfCranes(current);
        servingHomePoint = Optional.ofNullable(homes.serving().get(1));
        for (CraneMember member : traffic.members())
            craneOf(member).ifPresent(crane -> crane.setHomePoint(homes.serving().get(member.number())));
        traffic.setHomes(homes.serving());
        Set<BlockPos> written = new HashSet<>();
        Map<RackPosition, Integer> craneAt = new HashMap<>();
        homes.serving().forEach((number, point) -> craneAt.put(point, number));
        for (Map.Entry<RackPosition, HomePointStatus> entry : homes.statuses().entrySet()) {
            Optional<BlockPos> pos = current.worldPosOf(entry.getKey());
            if (pos.isEmpty())
                continue;
            written.add(pos.get().immutable());
            // "Crane 2 waits here" (issue #14): the home point names the crane it is paired with.
            homePointAt(pos.get()).ifPresent(home -> home.applyStatus(entry.getValue(),
                    craneAt.getOrDefault(entry.getKey(), 0)));
        }
        for (BlockPos pos : writtenHomePoints) {
            if (!written.contains(pos))
                homePointAt(pos).ifPresent(WarehouseHomePointBlockEntity::clearStatus);
        }
        writtenHomePoints.clear();
        writtenHomePoints.addAll(written);
    }

    /**
     * What one home point is doing, in the order the rules apply: "only one per crane" always holds, then the rails,
     * then the two reasons a warehouse does not send its crane anywhere at all ({@link HomeReturn}).
     */
    private HomePointStatus statusOfHomePoint(WarehouseLayout current, RackPosition rack, @Nullable RackPosition first,
                                              boolean reachable) {
        if (!rack.equals(first))
            return HomePointStatus.SECOND;
        if (!reachable)
            return HomePointStatus.UNREACHABLE;
        if (current.branchCount() <= 1)
            return HomePointStatus.SINGLE_AISLE;
        if (WareworksConfig.returnHomeIdleTicks() <= HomeReturn.OFF)
            return HomePointStatus.SWITCHED_OFF;
        return HomePointStatus.SERVING;
    }

    /**
     * Whether this warehouse's crane can really drive to {@code rack} — the question a member's goggles ask about the
     * aisle it stands on (M22, issue #2, {@link AisleAssignment.State#UNREACHABLE}).
     * <p>
     * A warehouse with no layout at all answers yes: it has nothing to say about reachability, and answering no would
     * paint every member of an unloaded warehouse gold. Asked from the crane's own point through the same
     * {@link dev.wareworks.core.warehouse.RouteTable#canDrive} the planner and the machine use, so a block, a plan and
     * a crane can never mean three different things by "it can get there".
     */
    public boolean craneCanReach(RackPosition rack) {
        Objects.requireNonNull(rack, "rack");
        WarehouseLayout current = layout;
        return current == null || craneCanDriveTo(current, rack);
    }

    /**
     * Whether the crane could drive from where it stands to {@code rack} — the very question {@code CraneMotion}
     * answers, asked through {@link dev.wareworks.core.warehouse.RouteTable#canDrive} so that the lamp on the block and
     * the machine can never mean two different things by "it can get there".
     * <p>
     * A dock whose chunk is away is asked from position 0 of the aisle at the dock instead, which is where its crane
     * parks: an unload must not turn a working home point red. The same default catches a crane named on an aisle this
     * warehouse no longer has, which is the {@code pose.branch() < current.branchCount()} guard below.
     */
    private boolean craneCanDriveTo(WarehouseLayout current, RackPosition rack) {
        if (traffic.active()) {
            // A warehouse with several cranes can reach what any of its cranes can (issue #14).
            for (CraneMember member : traffic.members()) {
                Optional<StackerCraneBlockEntity> crane = craneOf(member);
                CranePose pose = crane.map(found -> found.craneState().pose()).orElse(null);
                boolean onIt = pose != null && pose.branch() < current.branchCount();
                if (current.routes().canDrive(onIt ? pose.branch() : member.siteBranch(),
                        onIt ? pose.x() : member.siteX(), rack.branch(), rack.x()))
                    return true;
            }
            return false;
        }
        int from = RackPosition.FIRST_BRANCH;
        double fromX = 0.0;
        Optional<StackerCraneBlockEntity> dock = linkedDockEntity();
        if (dock.isPresent()) {
            CranePose pose = dock.get().craneState().pose();
            if (pose.branch() < current.branchCount()) {
                from = pose.branch();
                fromX = pose.x();
            }
        }
        return current.routes().canDrive(from, fromX, rack.branch(), rack.x());
    }

    private Optional<WarehouseHomePointBlockEntity> homePointAt(BlockPos pos) {
        if (level == null || level.isClientSide || !level.isLoaded(pos))
            return Optional.empty();
        return level.getBlockEntity(pos) instanceof WarehouseHomePointBlockEntity home && !home.isRemoved()
                ? Optional.of(home) : Optional.empty();
    }

    /**
     * Every home point this controller lit goes dark, because this warehouse is gone or this controller is — the
     * counterpart of {@link #refreshHomePoints}, which is what switched those lamps on. Needs no layout: the positions
     * are world positions.
     */
    private void clearAllHomePointStates() {
        for (BlockPos pos : List.copyOf(writtenHomePoints))
            homePointAt(pos).ifPresent(WarehouseHomePointBlockEntity::clearStatus);
        writtenHomePoints.clear();
        servingHomePoint = Optional.empty();
    }

    /**
     * Re-counts what the aisle's rules are doing for the goggle lines (M15, issue #3).
     * <p>
     * It judges the controller's <b>own copy</b>, not the keepers, so the numbers describe what the warehouse is
     * really enforcing — including the rules of a keeper whose chunk is not loaded, which still cap and still reserve.
     * An aisle without rules leaves the loop immediately and reads no counter at all; a rule that governs nothing
     * (shadowed, inert or without a number) never reaches {@code stockLevelsOf} either, which is
     * {@code StockRules#evaluate}'s own guarantee.
     */
    private void refreshStockRuleCounts() {
        if (stockRules.isEmpty()) {
            governingRules = 0;
            rulesBelowMinimum = 0;
            rulesAtMaximum = 0;
            return;
        }
        int governing = 0;
        int below = 0;
        int atMaximum = 0;
        for (StockRuleEvaluation<ItemKey> evaluation : stockRuleEvaluations()) {
            if (!evaluation.status().governs())
                continue;
            governing++;
            if (evaluation.status() == StockRuleStatus.BELOW_MINIMUM)
                below++;
            else if (evaluation.status() == StockRuleStatus.AT_MAXIMUM)
                atMaximum++;
        }
        governingRules = governing;
        rulesBelowMinimum = below;
        rulesAtMaximum = atMaximum;
    }

    /**
     * How many stock rules of this aisle really govern an item — the number the controller's goggles and the aisle
     * summary display show (M15, issue #3).
     * <p>
     * Derived state, refreshed by the rule tick every {@code stockRuleIntervalTicks} and never saved, so it can be a
     * tick or two behind what a keeper's screen shows and reads 0 for the first rule tick after a load, and 0 while the
     * controller has no aisle (the rule tick does not run then). Nothing that moves an item ever reads it: enforcement
     * asks {@link #stockRules()} itself.
     */
    public int governingStockRuleCount() {
        return governingRules;
    }

    /** Governing rules of this aisle whose item the warehouse is short of ({@link #governingStockRuleCount()}). */
    public int stockRulesBelowMinimum() {
        return rulesBelowMinimum;
    }

    /** Governing rules of this aisle that stop their item from being stored ({@link #governingStockRuleCount()}). */
    public int stockRulesAtMaximum() {
        return rulesAtMaximum;
    }

    // --- automatic restocking (M15 part 2, issue #3) ---------------------------------------------------------------

    /**
     * Server: the warehouse's own restocking pass. Runs inside the rule tick, i.e. every
     * {@code stockRuleIntervalTicks} and never per tick, and starts <b>at most one</b> production order: the aisle's
     * rows are walked in rule order, item and fluid rows merged ({@link RestockPass}, issue #83), and the first row
     * whose start is accepted orders.
     * <p>
     * <b>A satisfied warehouse pays almost nothing for it.</b> The evaluation of the rules has already been made for
     * the counts and the lamps; if no governing rule is short of its minimum and no rule is paused, this method
     * returns before it resolves a single production station or builds an availability snapshot. Only a warehouse that
     * really is missing something walks its patterns — one block entity lookup per production station, the same method
     * a terminal request uses.
     * <p>
     * <b>The ingredients are measured against the reserve.</b> The availability handed to the planner is
     * {@link StockAvailability#of} for {@link StockAccess#AUTOMATION}, which is the same path a redstone request
     * already takes: an automatic order can never spend items a rule protects, whether it asks for them directly or
     * reaches them through a pattern.
     */
    private void tickRestocking(long now) {
        if (stockRules.isEmpty()) {
            clearRestockOutcomes();
            return;
        }
        // Item rows and fluid rows apart (issue #83, B1): a FLUID row is an empty placeholder in the item list, so its
        // mB numbers never reach the item planner keyed by its filled container.
        List<StockRuleEvaluation<ItemKey>> items = itemStockRuleEvaluations();
        List<StockRuleEvaluation<FluidKey>> fluids = fluidStockRuleEvaluations();
        boolean anyShort = false;
        for (StockRuleEvaluation<ItemKey> evaluation : items) {
            if (evaluation.status() == StockRuleStatus.BELOW_MINIMUM && !stockPauses.containsKey(evaluation.key())) {
                anyShort = true;
                break;
            }
        }
        if (!anyShort)
            anyShort = RestockRows.anyFluidShort(fluids, fluidPauses::containsKey);
        // Nothing to order, nothing already being made and nothing paused: every outcome would refine to the plain
        // status anyway, so the whole pass — patterns, availability snapshot, planner — is skipped and the overlay is
        // dropped. An order that is already running keeps the pass alive although no rule reads as short: its own
        // result counts towards the minimum ({@code StockLevels#pipeline()}), and "being made now" is exactly what
        // that rule has to say while it does.
        if (!anyShort && stockPauses.isEmpty() && fluidPauses.isEmpty() && productionOrders.openRestockCount() == 0) {
            clearRestockOutcomes();
            return;
        }
        // Package mode (issue #40): automatic restocking is off, which every surface reports with package mode as the
        // reason (RestockOutcome.PACKAGE_MODE, review fix); the rules keep counting, capping and holding back.
        RestockLimits limits = PackageModeGate.enabled() ? RestockLimits.OFF : WareworksConfig.restockLimits();
        // Resolved once for the whole pass, and only when an order could actually come of it.
        List<AislePattern> offered = anyShort && limits.enabled() ? aislePatterns() : List.of();
        // A pattern that makes a fluid is no item row's pattern (ADR-096) but a fluid row's (issue #83, D3); a pattern
        // with a fluid cell is an item row's (D2). The availability snapshot is only taken when a pattern is offered, and
        // the fluid supply only when one of them has a fluid cell or makes a fluid, so an aisle without fluid patterns
        // pays nothing for it.
        List<AislePattern> itemPatterns = offered.stream().filter(candidate -> !candidate.pattern().makesFluid())
                .toList();
        ToLongFunction<ItemKey> available = offered.isEmpty() ? key -> 0L
                : StockAvailability.of(stockRules(), StockAccess.AUTOMATION, availabilityLookup());
        // A filter cell is paid with free stock only, like every ingredient of an automatic order (ADR-082).
        IngredientChoices<ItemKey> choices = ingredientChoices(itemPatterns, available);
        FluidSupply<ItemKey> fluidBase = offered.stream().anyMatch(candidate -> candidate.pattern().hasFluids()
                || candidate.pattern().makesFluid()) ? automationFluidSupply() : FluidSupply.none();
        productionOrders.setMaxOpenOrders(configuredMaxProductionOrders());
        RestockRows.Pass pass = new RestockRows.Pass(limits, productionOrders.openRestockCount(),
                productionOrders.isFull(), available, choices, RestockRows.calledForItems(items),
                RestockRows.calledForFluids(fluids), offered, fluidBase);
        // The rows in the aisle's rule order, item and fluid rows merged (spec D5): the first row that would order and
        // whose start is accepted orders, every later one is DEFERRED, and a refused start hands the turn on.
        List<RestockRows.KeeperRow> rows = RestockRows.rows(this, pass, items, fluids, stockRules);
        List<RestockPass.Result<ItemKey>> results = RestockPass.run(rows);
        applyRestockOutcomes(rows, results, limits == RestockLimits.OFF && PackageModeGate.enabled());
    }

    /**
     * Starts the order a decision asks for: an ordinary production order with <b>no request behind it</b>
     * ({@code ProductionOrder#restock}). Nothing new is invented — the crane fetches the ingredients with the same
     * {@code SUPPLY} jobs, the machine works, and the result comes back through a warehouse input and is stored by an
     * ordinary {@code STORE} job.
     *
     * @return whether an order was really started; when not, the row reads why ({@code RestockRows.ItemRow}) and the
     *         next row that would order gets its turn in the same pass (issue #83)
     */
    boolean startRestockOrder(RestockDecision<ItemKey> decision, List<AislePattern> patterns,
            ToLongFunction<ItemKey> available, IngredientChoices<ItemKey> choices) {
        if (level == null || layout == null || decision.pattern().isEmpty() || PackageModeGate.enabled())
            return false;
        ProductionPattern<ItemKey> chosen = decision.pattern().get();
        RackPosition station = null;
        for (AislePattern candidate : patterns) {
            // Identity: the decision was made from exactly these pattern objects, in this pass.
            if (candidate.pattern() == chosen) {
                station = candidate.station();
                break;
            }
        }
        if (station == null)
            return false;
        // The planner's own run count, not a second derivation of it: it already bounded the runs by the rule's
        // headroom, by what one order may spend in ingredient items and by what the ingredients allow, and rounding the
        // amount up again here would order more than the rule may have (M15 review fix).
        int runs = Math.min(decision.runs(), ProduciblePlanner.runsPossible(chosen, available, choices));
        if (runs < 1)
            return false;
        ProductionOrder<ItemKey, RackPosition> order;
        if (chosen.hasChoices()) {
            // A filter cell becomes the keys one payment chose, the largest free stock first (ADR-082); a payment that
            // falls short starts nothing.
            Optional<List<NodeLine<ItemKey>>> lines = restockLines(chosen, runs, available, choices);
            if (lines.isEmpty())
                return false;
            order = ProductionOrder.restock(UUID.randomUUID(), station, chosen, runs, lines.get(), UUID::randomUUID,
                    level.getGameTime(), productionTimeoutTicks());
        } else {
            order = ProductionOrder.restock(UUID.randomUUID(), station, chosen, runs, UUID::randomUUID,
                    level.getGameTime(), productionTimeoutTicks());
        }
        order = selectorBound(order, runs);
        if (!productionOrders.add(order))
            return false;
        selectors.invalidate();
        setChanged();
        markChunkKeepDirty(); // M19: an automatic restock order is work like any other order
        return true;
    }

    /**
     * The concrete lines of {@code runs} runs of a pattern with filter cells (ADR-082), paid once out of a fresh budget
     * over {@code available} in {@link ChoiceAllocator#payOrder} order; empty when any ingredient falls short.
     */
    private static Optional<List<NodeLine<ItemKey>>> restockLines(ProductionPattern<ItemKey> pattern, int runs,
            ToLongFunction<ItemKey> available, IngredientChoices<ItemKey> choices) {
        PlanBudget<ItemKey> budget = PlanBudget.of(available);
        ChoiceAllocator.FreeMemo<ItemKey> free = new ChoiceAllocator.FreeMemo<>(choices);
        ItemKey result = pattern.result().key();
        List<ProductionEntry<ItemKey>> ingredients = pattern.ingredients();
        List<List<NodeLine<ItemKey>>> segments = new ArrayList<>(Collections.nCopies(ingredients.size(), null));
        for (int index : ChoiceAllocator.payOrder(pattern, choice -> choices.candidates(pattern, choice), budget)) {
            ProductionEntry<ItemKey> ingredient = ingredients.get(index);
            long need = (long) ingredient.count() * runs;
            if (!pattern.isChoice(ingredient.key())) {
                if (budget.take(ingredient.key(), need) < need)
                    return Optional.empty();
                segments.set(index, List.of(NodeLine.exact(ingredient.key(), need)));
                continue;
            }
            ChoiceAllocator.Payment<ItemKey> payment = ChoiceAllocator.pay(ingredient.count(), runs,
                    choices.candidates(pattern, ingredient.key()), budget, choices, result::equals, free);
            if (payment.remainderRuns() > 0)
                return Optional.empty();
            List<NodeLine<ItemKey>> lines = new ArrayList<>(payment.parts().size());
            for (ChoiceAllocator.Part<ItemKey> part : payment.parts())
                lines.add(NodeLine.chosen(part.key(), (long) part.runs() * ingredient.count(), ingredient.key()));
            segments.set(index, lines);
        }
        List<NodeLine<ItemKey>> all = new ArrayList<>();
        for (List<NodeLine<ItemKey>> segment : segments)
            all.addAll(segment);
        return Optional.of(List.copyOf(all));
    }

    /**
     * Keeps what the pass decided, for every surface that reports it: an item row's outcome by its item, a fluid row's
     * by its fluid (issue #83), so an ITEMS row and a FLUID row on the same filled container never share one. Outcomes
     * that say nothing ({@link RestockOutcome#NOT_GOVERNING}, {@link RestockOutcome#SATISFIED}) are left out, so a
     * warehouse whose rules are all met holds empty maps, and each map instance is only replaced when something really
     * changed — which is what keeps the per-tick evaluation cache valid.
     *
     * @param results the pass's results, one per row of {@code rows} in the same order
     */
    private void applyRestockOutcomes(List<RestockRows.KeeperRow> rows, List<RestockPass.Result<ItemKey>> results,
            boolean packageMode) {
        Map<ItemKey, RestockOutcome> next = new LinkedHashMap<>();
        Map<ItemKey, ItemKey> missing = new LinkedHashMap<>();
        Map<FluidKey, RestockOutcome> fluidNext = new LinkedHashMap<>();
        Map<FluidKey, ItemKey> fluidMissing = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            RestockPass.Result<ItemKey> result = results.get(i);
            RestockOutcome outcome = packageMode && result.outcome() == RestockOutcome.DISABLED
                    ? RestockOutcome.PACKAGE_MODE : result.outcome();
            boolean says = outcome != RestockOutcome.NOT_GOVERNING && outcome != RestockOutcome.SATISFIED;
            switch (rows.get(i)) {
                case RestockRows.ItemRow item -> {
                    if (says)
                        next.put(item.key(), outcome);
                    result.missing().ifPresent(key -> missing.put(item.key(), key));
                }
                case RestockRows.FluidRow fluid -> {
                    if (says)
                        fluidNext.put(fluid.fluid(), outcome);
                    result.missing().ifPresent(key -> fluidMissing.put(fluid.fluid(), key));
                }
            }
        }
        if (!next.equals(restockOutcomes))
            restockOutcomes = Map.copyOf(next);
        if (!missing.equals(restockMissing))
            restockMissing = Map.copyOf(missing);
        if (!fluidNext.equals(fluidRestockOutcomes))
            fluidRestockOutcomes = Map.copyOf(fluidNext);
        if (!fluidMissing.equals(fluidRestockMissing))
            fluidRestockMissing = Map.copyOf(fluidMissing);
    }

    private void clearRestockOutcomes() {
        if (!restockOutcomes.isEmpty())
            restockOutcomes = Map.of();
        if (!restockMissing.isEmpty())
            restockMissing = Map.of();
        if (!fluidRestockOutcomes.isEmpty())
            fluidRestockOutcomes = Map.of();
        if (!fluidRestockMissing.isEmpty())
            fluidRestockMissing = Map.of();
    }

    /** Automatic orders open for {@code key} (issue #83: read by {@code RestockRows}). */
    int openRestockOrdersFor(ItemKey key) {
        return productionOrders.openRestockCountFor(key);
    }

    /** Automatic orders open that make the fluid {@code fluidId} (issue #83: read by {@code RestockRows}). */
    int openRestockOrdersForFluid(String fluidId) {
        return productionOrders.openRestockCountForFluid(fluidId);
    }

    /**
     * The room the bays have for {@code fluid} once made (issue #83, ADR-097 P11): what {@link #tankReturnBays} can take
     * of it less what the open orders that make it still owe, at least 0. The keeper's maximum is not part of it: a
     * fluid row checks its own maximum against the pipeline.
     */
    long madeFluidBayRoom(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        long room = 0L;
        for (PlannerInput.TankBay<RackPosition> bay : tankReturnBays(fluid))
            room = room > Long.MAX_VALUE - Math.max(0L, bay.millibuckets()) ? Long.MAX_VALUE
                    : room + Math.max(0L, bay.millibuckets());
        return Math.max(0L, room - Math.max(0L, outstandingFluid(PatternFluids.idOf(fluid.getFluid()))));
    }

    /**
     * Whether made {@code fluid} could reach the stock at all (issue #83, ADR-097): a tank crane reaches one of the
     * aisle's Fluid Intakes and one bay that takes the fluid ({@link #tankReturnBays}). Which intake the player's machine
     * really feeds is not checked; the plumbing is the player's.
     */
    boolean madeFluidCollectable(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        if (level == null || level.isClientSide || layout == null)
            return false;
        List<RackPosition> intakes = new ArrayList<>();
        for (LocationRecord record : fluidInputStations())
            intakes.add(record.position());
        if (intakes.isEmpty())
            return false;
        List<RackPosition> bays = new ArrayList<>();
        for (PlannerInput.TankBay<RackPosition> bay : tankReturnBays(fluid))
            bays.add(bay.bay());
        return dispatch.tankCraneCollects(level, layout, intakes, bays);
    }

    /**
     * The chain a FLUID keeper row would start for {@code mb} of {@code fluid} (issue #83, D3), or the refusal in its
     * way; counted, so a test can tell that a deferred row was never planned.
     */
    Optional<ProductionPlanResult<ItemKey, RackPosition>> planRestockFluid(
            ProductionPlanInput<ItemKey, RackPosition> input, FluidKey fluid, long mb) {
        restockFluidPlans++;
        return planFluidProduction(input, fluid, mb);
    }

    /** GameTests only (issue #83): how often a FLUID keeper row has planned since this controller was loaded. */
    public int restockFluidPlanCountForTest() {
        return restockFluidPlans;
    }

    /** GameTests only (issue #83): stops making the fluid {@code fluidId} as a lost batch would, with nothing lost. */
    public void pauseFluidProductionForTest(String fluidId, StockRulePause.Cause cause) {
        pauseFluidProduction(Objects.requireNonNull(fluidId, "fluidId"), Objects.requireNonNull(cause, "cause"), 0L);
    }

    /** Whether the aisle's production order queue is full, so no order of any kind could be started. */
    boolean productionQueueFull() {
        return productionOrders.isFull();
    }

    /**
     * The ingredient the rule for {@code key} is waiting for a player to supply, or empty when it is not waiting for
     * one ({@link RestockOutcome#WAITING_FOR_INGREDIENTS}, M15 part 2). This is what the keeper's screen names.
     */
    public Optional<ItemKey> restockMissingIngredient(ItemKey key) {
        return Optional.ofNullable(restockMissing.get(Objects.requireNonNull(key, "key")));
    }

    /** What automatic restocking last decided about {@code key}; {@link RestockOutcome#NOT_GOVERNING} when nothing. */
    public RestockOutcome restockOutcomeOf(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return restockOutcomes.getOrDefault(key, RestockOutcome.NOT_GOVERNING);
    }

    /**
     * What automatic restocking last decided about the FLUID row of {@code fluid} (issue #83);
     * {@link RestockOutcome#NOT_GOVERNING} when nothing.
     */
    public RestockOutcome fluidRestockOutcomeOf(FluidKey fluid) {
        Objects.requireNonNull(fluid, "fluid");
        return fluidRestockOutcomes.getOrDefault(fluid, RestockOutcome.NOT_GOVERNING);
    }

    /**
     * What the FLUID row of {@code fluid} waits for a player to supply (issue #83): a missing fluid as its filled
     * bucket, or an item; empty when it waits for nothing.
     */
    public Optional<ItemKey> fluidRestockMissing(FluidKey fluid) {
        return Optional.ofNullable(fluidRestockMissing.get(Objects.requireNonNull(fluid, "fluid")));
    }

    /**
     * {@code status} refined by what automatic restocking is doing about {@code key} — the one value every surface
     * shows ({@link RestockOutcome#refine}).
     * <p>
     * It takes the status rather than computing it, because the caller has just measured the levels itself and a
     * second, cached answer could be a tick out of date: a terminal row has to turn in the same tick the request that
     * emptied the reserve was accepted, not on the next one.
     */
    public StockRuleStatus refineStockRuleStatus(ItemKey key, StockRuleStatus status) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(status, "status");
        return restockOutcomeOf(key).refine(status);
    }

    /**
     * Server: the <b>safety stop</b>. An order ended with ingredients already handed to a machine and no result, so the
     * warehouse stops making that item and waits for the player ({@link StockRulePause}).
     * <p>
     * <b>It covers every kind of order</b> (M20, ADR-032): a player's click, a redstone request, a step of a chain and a
     * rule's own refill alike. M15 armed it only for an automatic order because that was the only order the warehouse
     * repeated by itself; a chain repeats just as well, and rebuilding the same chain into the same broken machine is the
     * drain ADR-027 exists to stop. The one way back is a player's own action ({@link #resumeStockRule}) — never a timer.
     * <p>
     * Only the making stops: a rule keeps its maximum, keeps its reserve, and the keeper's comparator still calls for the
     * item, so a player's own farm goes on running. A second loss for the same item adds its unrecovered items to the
     * first pause rather than replacing it, because what a player has to be told is the whole cost.
     */
    private void pauseProduction(ItemKey key, StockRulePause.Cause cause, long unrecovered) {
        StockRulePause before = stockPauses.get(key);
        StockRulePause next = before == null ? new StockRulePause(cause, unrecovered)
                : new StockRulePause(before.cause(), before.unrecovered() + Math.max(0L, unrecovered));
        if (next.equals(before))
            return;
        stockPauses.put(key, next);
        // "Stop making it" has to mean the orders that are already out, too: a second batch may be on its way to the
        // very machine that swallowed the first — one more automatic order (M15 review fix) or, since M20, another
        // chain's step for the same item. Cancelling reroutes what the crane is still carrying back into storage
        // (cancelSupplyJobsOf), so only what a machine already took is lost, and a cancelled step takes the rest of its
        // own plan with it (onProductionOrderEnded).
        cancelOpenOrdersFor(key);
        // The overlay is rebuilt by the next pass; invalidating it here makes the paused state visible in this tick,
        // which is the tick a player watching the keeper sees the order fail in.
        restockOutcomes = withOutcome(key, RestockOutcome.PAUSED);
        refreshProductionStops();
        setChanged();
        Wareworks.LOGGER.info("The warehouse at {} stopped making {} ({}): {} ingredient items were not recovered",
                worldPosition, key, cause.name().toLowerCase(java.util.Locale.ROOT), next.unrecovered());
    }

    /**
     * Server: lets the warehouse make {@code key} again after a player has looked at their machine. This is the one way
     * back from the safety stop, whatever armed it — a rule's own order, a player's click, a redstone request or a step
     * of a chain (M20) — and it is deliberately a <b>player's</b> action: the warehouse cannot tell a fixed machine from
     * a broken one, and retrying by itself would feed the same machine a second batch. Never a timer.
     *
     * @return whether a pause was really lifted
     */
    public boolean resumeStockRule(ItemKey key) {
        Objects.requireNonNull(key, "key");
        if (level == null || level.isClientSide || stockPauses.remove(key) == null)
            return false;
        restockOutcomes = withoutOutcome(key);
        refreshProductionStops();
        setChanged();
        return true;
    }

    /**
     * Server: lets every loaded production station of this aisle show on its own block whether the safety stop is holding
     * one of the things it makes ({@code WarehouseProductionBlock#STOPPED}, M20, ADR-032).
     * <p>
     * <b>A warehouse that has never lost a batch pays almost nothing for it</b>: after one sweep per load
     * ({@link #stopsSwept}) it returns before resolving a single block entity while there is no pause and nothing lit.
     * The sweep itself, and every pass with something to say, costs one block entity lookup per production station of the
     * aisle — a handful, taken from the membership index rather than from any search — and each station writes a block
     * state only when its own lamp really changed, exactly as a stock keeper's does.
     * <p>
     * It runs where the stop changes ({@link #pauseProduction}, {@link #resumeStockRule},
     * {@link #onStockRulesChanged}) so a player sees the lamp in the tick they caused it, and once per rule pass, which is
     * what picks up a pattern that was edited afterwards and a controller that has just come back from a save.
     * <p>
     * <b>A station whose chunk is not loaded is remembered, not forgotten.</b> Its lamp cannot be read or written, so
     * dropping it from {@link #stoppedStations} would lose the only record that it may be burning; it stays in the set and
     * the next pass that can reach it decides.
     */
    private void refreshProductionStops() {
        if (level == null || level.isClientSide)
            return;
        if (stopsSwept && stockPauses.isEmpty() && fluidPauses.isEmpty() && stoppedStations.isEmpty())
            return;
        Set<BlockPos> shown = new LinkedHashSet<>();
        boolean complete = layout != null;
        if (layout != null) {
            for (LocationRecord record : productionStations()) {
                BlockPos pos = layout.rackPos(record.position());
                if (!level.isLoaded(pos)) {
                    // Nothing can be read or written here: keep a lamp this controller lit, and try again next pass.
                    complete = false;
                    if (stoppedStations.contains(pos))
                        shown.add(pos);
                    continue;
                }
                if (level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station && !station.isRemoved()
                        && station.refreshStoppedState(this))
                    shown.add(pos);
            }
        }
        for (BlockPos lit : stoppedStations) {
            if (!shown.contains(lit))
                clearProductionStop(lit);
        }
        stoppedStations.clear();
        stoppedStations.addAll(shown);
        stopsSwept |= complete;
    }

    /**
     * Every station this controller has lit stops showing the safety stop, because the aisle is gone or because this
     * controller is — the counterpart of {@link #refreshProductionStops}, exactly as
     * {@link #clearAllKeeperRuleStates} is the counterpart of the rule tick. Never called from a chunk unload, which
     * leaves a member exactly as it was (ADR-013).
     */
    private void clearAllProductionStops() {
        for (BlockPos lit : List.copyOf(stoppedStations))
            clearProductionStop(lit);
        stoppedStations.clear();
        // Whatever aisle comes next is a different set of stations, so it earns its own sweep (M20 review fix).
        stopsSwept = false;
    }

    /**
     * Puts out the stopped lamp of the block at {@code pos}, if a loaded production station is still standing there.
     * The position is a world position rather than a rack position on purpose: the caller may be the very code that is
     * taking the layout away, and a station that is no longer a member has no rack position at all any more.
     */
    private void clearProductionStop(BlockPos pos) {
        if (level == null || level.isClientSide || !level.isLoaded(pos))
            return;
        if (level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station && !station.isRemoved())
            station.clearStoppedState();
    }

    /**
     * Decides the lamp of the one production station at {@code pos} from this controller's pauses, and remembers the
     * answer in {@link #stoppedStations} — the single-station form of {@link #refreshProductionStops}, for a station that
     * has just joined the aisle. An unloaded or replaced block is left alone, exactly as a pass leaves it.
     */
    private void lightOrClearProductionStop(BlockPos pos) {
        if (level == null || level.isClientSide || !level.isLoaded(pos))
            return;
        if (!(level.getBlockEntity(pos) instanceof WarehouseProductionBlockEntity station) || station.isRemoved())
            return;
        if (station.refreshStoppedState(this))
            stoppedStations.add(pos);
        else
            stoppedStations.remove(pos);
    }

    /**
     * Cancels <b>every</b> open order that is making {@code key}, whoever asked for it (M20, ADR-032, widening the M15
     * review fix that cancelled the automatic ones).
     * <p>
     * "The warehouse has stopped making this" cannot mean "except for the batches already on their way": the machine
     * that swallowed the last batch is the very machine those orders are feeding, and one of them may be a step of
     * another chain that would go on committing ingredients level by level. A request that was waiting for such an order
     * is given its promise back, so nobody waits for items nobody will make.
     * <p>
     * Each cancellation goes through {@link #onProductionOrderEnded}, so a sibling that had already delivered
     * ingredients adds its own loss to the pause — what a player has to be told is the whole cost — and a cancelled step
     * takes the rest of its plan with it. The recursion that follows from it ends after the last open order, because an
     * order is only ever cancelled once.
     */
    private void cancelOpenOrdersFor(ItemKey key) {
        if (level == null)
            return;
        long now = level.getGameTime();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (!order.makes(Made.item(key)))
                continue;
            Optional<ProductionOrder<ItemKey, RackPosition>> cancelled = productionOrders.cancel(order.id(), now,
                    productionTimeoutTicks());
            if (cancelled.isPresent() && cancelled.get().isOpen())
                onProductionOrderTrimmed(order, cancelled.get()); // an engaged selector order (ADR-085)
            else
                cancelled.ifPresent(this::onProductionOrderEnded);
        }
    }

    /** The pause holding the rule for {@code key}, or empty when it is not paused. */
    public Optional<StockRulePause> stockRulePause(ItemKey key) {
        return Optional.ofNullable(stockPauses.get(Objects.requireNonNull(key, "key")));
    }

    /**
     * Whether the safety stop holds production of the fluid {@code fluidId} (issue #82, ADR-096 P4): the fluid's own
     * stop, never the item stop of its bucket.
     */
    public boolean isFluidProductionPaused(String fluidId) {
        return fluidPauses.containsKey(Objects.requireNonNull(fluidId, "fluidId"));
    }

    /** The pause holding production of the fluid {@code fluidId}, or empty when it is not stopped (issue #82). */
    public Optional<StockRulePause> fluidProductionPause(String fluidId) {
        return Optional.ofNullable(fluidPauses.get(Objects.requireNonNull(fluidId, "fluidId")));
    }

    /**
     * Server: the safety stop for a <b>fluid</b> (issue #82, ADR-096 P4), the sibling of {@link #pauseProduction}: a
     * fluid order ended with ingredients already at its machine and no fluid back, so the warehouse stops making that
     * fluid, cancels the other open orders that make it, and waits for a player at the station
     * ({@link #resumeFluidProduction}). A second loss adds its unrecovered items to the first.
     */
    private void pauseFluidProduction(String fluid, StockRulePause.Cause cause, long unrecovered) {
        StockRulePause before = fluidPauses.get(fluid);
        StockRulePause next = before == null ? new StockRulePause(cause, unrecovered)
                : new StockRulePause(before.cause(), before.unrecovered() + Math.max(0L, unrecovered));
        if (next.equals(before))
            return;
        fluidPauses.put(fluid, next);
        cancelOpenFluidOrdersFor(fluid);
        refreshProductionStops();
        setChanged();
        Wareworks.LOGGER.info("The warehouse at {} stopped making the fluid {} ({}): {} ingredient items were not "
                + "recovered", worldPosition, fluid, cause.name().toLowerCase(java.util.Locale.ROOT),
                next.unrecovered());
    }

    /**
     * Server: lets the warehouse make the fluid {@code fluidId} again after a player has looked at their machine
     * (issue #82): the fluid's half of {@link #resumeStockRule}, reached from the station's resume gesture.
     *
     * @return whether a pause was really lifted
     */
    public boolean resumeFluidProduction(String fluidId) {
        Objects.requireNonNull(fluidId, "fluidId");
        if (level == null || level.isClientSide || fluidPauses.remove(fluidId) == null)
            return false;
        dropFluidOutcome(fluidId);
        refreshProductionStops();
        setChanged();
        return true;
    }

    /**
     * Server: {@link #resumeFluidProduction} for a stop a <b>rule</b> armed only (issue #83, D8): what an edit of the
     * FLUID row that governs the fluid may lift, like an edit of an item row. A stop a player's order armed stays; only
     * the row's resume click (or the station's) lifts it.
     *
     * @return whether a pause was really lifted
     */
    public boolean resumeRuleBornFluidPause(String fluidId) {
        Objects.requireNonNull(fluidId, "fluidId");
        StockRulePause pause = fluidPauses.get(fluidId);
        return pause != null && pause.isRuleBorn() && resumeFluidProduction(fluidId);
    }

    /**
     * Forgets what restocking last decided about the FLUID row of {@code fluidId} (issue #83), as a new map: the
     * evaluation cache compares by identity (builder check 7), so a lifted stop never reads paused from a stale list.
     */
    private void dropFluidOutcome(String fluidId) {
        if (fluidRestockOutcomes.isEmpty() && fluidRestockMissing.isEmpty())
            return;
        Predicate<FluidKey> named = fluid -> RestockRows.idOf(fluid).filter(fluidId::equals).isPresent();
        if (fluidRestockOutcomes.keySet().stream().anyMatch(named)) {
            Map<FluidKey, RestockOutcome> next = new LinkedHashMap<>(fluidRestockOutcomes);
            next.keySet().removeIf(named);
            fluidRestockOutcomes = Map.copyOf(next);
        }
        if (fluidRestockMissing.keySet().stream().anyMatch(named)) {
            Map<FluidKey, ItemKey> next = new LinkedHashMap<>(fluidRestockMissing);
            next.keySet().removeIf(named);
            fluidRestockMissing = Map.copyOf(next);
        }
    }

    /** Cancels every open order that makes the fluid {@code fluid}, as {@link #cancelOpenOrdersFor} does for an item. */
    private void cancelOpenFluidOrdersFor(String fluid) {
        if (level == null)
            return;
        long now = level.getGameTime();
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.open()) {
            if (!order.makes(Made.fluid(fluid)))
                continue;
            productionOrders.cancel(order.id(), now, productionTimeoutTicks()).ifPresent(this::onProductionOrderEnded);
        }
    }

    /**
     * How many rules of this aisle the safety stop is holding — the count both goggle surfaces show. A fluid stop a
     * FLUID row's own order armed counts too (issue #83, P15: it is a stopped product of a rule); a fluid stop a
     * player's order armed does not, as a player-born item stop is not a rule's either.
     */
    public int pausedStockRuleCount() {
        int count = stockPauses.size();
        for (StockRulePause pause : fluidPauses.values()) {
            if (pause.isRuleBorn())
                count++;
        }
        return count;
    }

    /**
     * Forgets the pauses of items no rule governs any more — but only the ones a <b>rule</b> armed. A rule a player
     * deleted takes its pause with it, which is also one of the two ways to resume: writing the rule again starts from a
     * clean state.
     * <p>
     * <b>A pause armed by any other order is never forgotten by itself</b> (M20, ADR-032,
     * {@link StockRulePause.Cause#isRuleBorn()}). It has no rule it could belong to — the item may well be governed by
     * none at all, which is the normal case for an intermediate of a chain — so forgetting it here would let the very
     * next click rebuild the same chain into the same broken machine, which is the one thing the safety stop exists to
     * prevent. Such a pause is lifted only by a player ({@link #resumeStockRule}).
     *
     * @return whether anything was forgotten
     */
    private boolean pruneStockPauses() {
        boolean fluidRuleBorn = fluidPauses.values().stream().anyMatch(StockRulePause::isRuleBorn);
        if (stockPauses.isEmpty() && !fluidRuleBorn)
            return false;
        StockRules<ItemKey> rules = stockRules.rules();
        List<ItemKey> gone = new ArrayList<>();
        for (Map.Entry<ItemKey, StockRulePause> paused : stockPauses.entrySet()) {
            if (paused.getValue().isRuleBorn() && !rules.governsKey(paused.getKey()))
                gone.add(paused.getKey());
        }
        for (ItemKey key : gone) {
            stockPauses.remove(key);
            restockOutcomes = withoutOutcome(key);
        }
        // The fluid half (issue #83, D8): a stop a FLUID row's own order armed goes with the last governing row that
        // names its fluid. It runs whenever such a stop exists, also with no item stop at all.
        List<String> fluidsGone = new ArrayList<>();
        if (fluidRuleBorn) {
            Set<String> governed = new HashSet<>();
            for (FluidKey fluid : fluidStockRules().governedKeys())
                RestockRows.idOf(fluid).ifPresent(governed::add);
            for (Map.Entry<String, StockRulePause> paused : fluidPauses.entrySet()) {
                if (paused.getValue().isRuleBorn() && !governed.contains(paused.getKey()))
                    fluidsGone.add(paused.getKey());
            }
            for (String fluid : fluidsGone) {
                fluidPauses.remove(fluid);
                dropFluidOutcome(fluid);
            }
        }
        return !gone.isEmpty() || !fluidsGone.isEmpty();
    }

    /** {@link #restockOutcomes} with one more entry, as a new map (the cache compares by identity). */
    private Map<ItemKey, RestockOutcome> withOutcome(ItemKey key, RestockOutcome outcome) {
        if (restockOutcomes.get(key) == outcome)
            return restockOutcomes;
        Map<ItemKey, RestockOutcome> next = new LinkedHashMap<>(restockOutcomes);
        next.put(key, outcome);
        return Map.copyOf(next);
    }

    /** {@link #restockOutcomes} without one entry, as a new map. */
    private Map<ItemKey, RestockOutcome> withoutOutcome(ItemKey key) {
        if (!restockOutcomes.containsKey(key))
            return restockOutcomes;
        Map<ItemKey, RestockOutcome> next = new LinkedHashMap<>(restockOutcomes);
        next.remove(key);
        return Map.copyOf(next);
    }

    /**
     * How many items of {@code key} the given taker may still be promised: {@link #availableStock} for a
     * {@link StockAccess#PLAYER}, and what is left above a governing rule's reserve for
     * {@link StockAccess#AUTOMATION} (M15, issue #3). Without a rule for the key both are {@link #availableStock}.
     * <p>
     * {@link #availableStock} itself stays the warehouse's internal number — what the aisle really has to give. The
     * reserve is subtracted here, at the entry point of a request, and at the one place that entry point spends stock
     * on the taker's behalf: the ingredients of a production order the request starts ({@link StockAvailability#of} in
     * {@link #request}), so automation cannot reach a reserve through a pattern either.
     */
    public long availableTo(StockAccess access, ItemKey key) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(key, "key");
        // Package mode (issue #40): a package rule's reserve holds boxes of its address group back from automation too.
        return Math.min(stockRules().availableTo(access, key, availableStock(key)), packageAvailableTo(access, key));
    }

    /**
     * How many more items of {@code key} this warehouse may still <b>store</b> ({@code PlannerInput#storeHeadroom},
     * M15, issue #3): the maximum of a governing rule, minus what is in the racks and what a transport job is
     * carrying in, plus what an open production order is still expected to bring back.
     * <p>
     * {@link Long#MAX_VALUE} when no rule governs the key, and then it costs a single map lookup: the three counters
     * are only read for an item a rule really caps, so a warehouse without rules pays nothing for the question.
     * <p>
     * The {@code + outstandingResult} allowance is the rule "the warehouse always takes back what it sent out for": a
     * pattern makes whole runs, so an order for 32 regularly comes back as 36, and without it the surplus would be
     * refused at the input and strand the order.
     */
    public long storeHeadroom(ItemKey key) {
        Objects.requireNonNull(key, "key");
        // Package mode (issue #40): a box is also held to the maximum of every package rule its address matches. A single
        // config read and nothing else with the switch off.
        long packages = Math.min(packageHeadroom(key, false), looseDrainHeadroom(key));
        Optional<StockRule<ItemKey>> rule = stockRules().ruleFor(key);
        if (rule.isEmpty())
            return packages;
        return Math.min(packages,
                rule.get().headroom(stock.count(key), inbound(key), productionOrders.outstandingResult(key)));
    }

    // --- package rules (issue #40, package mode, design §7) ---------------------------------------------------------

    /**
     * The package rules that act right now: the aisle's {@link RuleUnit#PACKAGES} rows while the world's package-mode
     * switch is on, none while it is off (the rows are kept, and do nothing). Server only.
     */
    private PackageRules activePackageRules() {
        if (!PackageModeGate.enabled() || level == null || level.isClientSide)
            return PackageRules.empty();
        return stockRules.packageRules();
    }

    /**
     * How many more boxes like {@code key} may come in under the package rules' maxima: the least headroom of every
     * matching rule, each measured over its whole address group as {@code maximum - stored - inbound}, and with
     * {@code countInputs} also minus the boxes of the group that already wait in this warehouse's inputs.
     * {@link Long#MAX_VALUE} for anything but a package, without a matching rule with a maximum, and with package mode
     * off.
     * <p>
     * What a transport job is carrying in is counted (design critique m4), so several cranes or inputs cannot overshoot a
     * cap by a box each. A box that a job has reserved room for but not picked up yet is counted twice at the input gate
     * (inbound and waiting), which only ever refuses a box a moment early: it waits outside and is offered again.
     */
    private long packageHeadroom(ItemKey key, boolean countInputs) {
        PackageRules rules = activePackageRules();
        if (rules.isEmpty() || !PackageModeGate.isPackage(key))
            return Long.MAX_VALUE;
        String address = packageAddresses.of(key);
        if (!rules.capsAny(address))
            return Long.MAX_VALUE;
        long[] waiting = countInputs ? rules.perRule(packagesWaitingInInputs()) : null;
        return rules.headroom(address, rules.perRule(packagesStoredByAddress()), rules.perRule(packagesInbound()),
                waiting);
    }

    /**
     * Package mode's maximum at a warehouse input's entrance (issue #40, design critique M5): how many boxes like
     * {@code key} the input may still take in, {@link Long#MAX_VALUE} when no package rule caps them. A box over the
     * cap is refused at the entrance and waits with its sender (belt, funnel, Frogport), where a Package Filter can route
     * it elsewhere, instead of taking one of the input's few slots and blocking every other address behind it.
     */
    public long packageAdmitRoom(ItemKey key) {
        Objects.requireNonNull(key, "key");
        return packageHeadroom(key, true);
    }

    /**
     * How many boxes like {@code key} the given taker may still be promised under the package rules' reserves:
     * {@link Long#MAX_VALUE} for a player, for anything but a package, without a matching reserve and with package mode
     * off; otherwise the least that every matching rule leaves above its reserve of its group's available boxes.
     */
    private long packageAvailableTo(StockAccess access, ItemKey key) {
        if (access == StockAccess.PLAYER)
            return Long.MAX_VALUE;
        PackageRules rules = activePackageRules();
        if (rules.isEmpty() || !PackageModeGate.isPackage(key))
            return Long.MAX_VALUE;
        String address = packageAddresses.of(key);
        if (!rules.reservesAny(address))
            return Long.MAX_VALUE;
        return rules.availableTo(access, address, rules.perRule(packagesAvailableByAddress(itemPromisedByKey())));
    }

    /** Boxes in the racks per address; rebuilt only when the stock index changed (one pass over its totals). */
    private Map<String, Long> packagesStoredByAddress() {
        long revision = stock.revision();
        if (revision == packageStoredRevision)
            return packageStoredByAddress;
        Map<String, Long> byAddress = new HashMap<>();
        for (Map.Entry<ItemKey, Long> entry : stock.totals().entrySet()) {
            if (PackageModeGate.isPackage(entry.getKey()))
                byAddress.merge(packageAddresses.of(entry.getKey()), entry.getValue(), Long::sum);
        }
        packageStoredByAddress = Map.copyOf(byAddress);
        packageStoredRevision = revision;
        return packageStoredByAddress;
    }

    /**
     * Boxes a transport job is carrying in per address: the room reserved for each box key ({@link #inbound}), from one
     * walk over the reservation ledger.
     */
    private Map<String, Long> packagesInbound() {
        long now = level == null ? Long.MIN_VALUE : level.getGameTime();
        if (level != null && now == packageInboundTick)
            return packageInboundByAddress;
        packageInboundByAddress = readPackagesInbound();
        packageInboundTick = now;
        return packageInboundByAddress;
    }

    /** {@link #packagesInbound}, read now: one walk over the reservation ledger. */
    private Map<String, Long> readPackagesInbound() {
        Set<ItemKey> boxes = new HashSet<>();
        for (Reservation<ItemKey, RackPosition> reservation : dispatch.reservations().reservations()) {
            if (reservation.kind() == Reservation.Kind.CAPACITY && PackageModeGate.isPackage(reservation.key()))
                boxes.add(reservation.key());
        }
        if (boxes.isEmpty())
            return Map.of();
        Map<String, Long> byAddress = new HashMap<>();
        for (ItemKey box : boxes)
            byAddress.merge(packageAddresses.of(box), inbound(box), Long::sum);
        return byAddress;
    }

    /**
     * Boxes waiting in this warehouse's loaded inputs per address. Read from their buffers only when an input's buffer
     * changed, loaded or went away since the last read ({@link WarehouseInputBlockEntity#bufferRevision()}); a refused
     * funnel that asks again reads the kept answer.
     */
    private Map<String, Long> packagesWaitingInInputs() {
        if (level == null || layout == null)
            return Map.of();
        long revision = WarehouseInputBlockEntity.bufferRevision();
        if (revision == packageWaitingRevision)
            return packageWaitingByAddress;
        packageWaitingByAddress = readPackagesWaitingInInputs();
        packageWaitingRevision = revision;
        return packageWaitingByAddress;
    }

    /** {@link #packagesWaitingInInputs}, read now from every loaded input's buffer. */
    private Map<String, Long> readPackagesWaitingInInputs() {
        Map<String, Long> byAddress = new HashMap<>();
        for (LocationRecord record : inputStations()) {
            BlockPos pos = layout.rackPos(record.position());
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof WarehouseInputBlockEntity input))
                continue;
            for (Map.Entry<ItemKey, Long> entry : input.bufferedItems().totals().entrySet()) {
                if (PackageModeGate.isPackage(entry.getKey()))
                    byAddress.merge(packageAddresses.of(entry.getKey()), entry.getValue(), Long::sum);
            }
        }
        return byAddress;
    }

    /**
     * Boxes a new request could still be promised per address: per stored box key what {@link #availableStock} would
     * answer, with what the open requests owe ({@code promised}) collected once for the whole pass.
     */
    private Map<String, Long> packagesAvailableByAddress(Map<ItemKey, Long> promised) {
        Map<String, Long> byAddress = new HashMap<>();
        for (Map.Entry<ItemKey, Long> entry : stock.totals().entrySet()) {
            ItemKey box = entry.getKey();
            if (!PackageModeGate.isPackage(box))
                continue;
            long available = stockLevelsOf(box, promised.getOrDefault(box, 0L)).available();
            if (available > 0L)
                byAddress.merge(packageAddresses.of(box), available, Long::sum);
        }
        return byAddress;
    }

    /**
     * {@code evaluated} with every <b>package row</b> judged as the package rule it is (issue #40): like a fluid row
     * ({@link #withFluidEvaluations}), the item set holds it as an empty placeholder, which reads "no limit set"; here
     * it is replaced at the same aisle index by its status over its address group, in boxes. Its minimum is a signal
     * only: nothing is ever restocked for it. With package mode off nothing is replaced, so a package row stays the
     * inert placeholder.
     */
    private List<StockRuleEvaluation<ItemKey>> withPackageEvaluations(List<StockRuleEvaluation<ItemKey>> evaluated) {
        PackageRules rules = activePackageRules();
        if (rules.isEmpty())
            return evaluated;
        long[] stocked = rules.perRule(packagesStoredByAddress());
        long[] inbound = rules.perRule(packagesInbound());
        long[] available = rules.perRule(packagesAvailableByAddress(itemPromisedByKey()));
        List<StockRuleEvaluation<ItemKey>> merged = new ArrayList<>(evaluated);
        for (int position = 0; position < rules.size(); position++) {
            int index = rules.rule(position).index();
            Optional<KeeperRule> row = stockRules.configuredAt(index);
            if (row.isEmpty() || index >= merged.size())
                continue;
            StockLevels levels = rules.levelsOf(position, stocked, inbound, available);
            merged.set(index, new StockRuleEvaluation<>(index, row.get().rule(), rules.statusOf(position, levels),
                    levels));
        }
        return List.copyOf(merged);
    }

    /**
     * Room an <b>intermediate</b> of a production plan has under its own maximum ({@link ProductionPlanInput#headroom()},
     * M20): the same numbers as {@link #storeHeadroom} <b>without</b> the "the warehouse always takes back what it sent
     * out for" allowance.
     * <p>
     * The allowance is right where it is used — a store must never strand the surplus of a run — but it is wrong as the
     * answer to "may this chain make four planks at a time", because it counts what <i>other</i> open orders are expected
     * to bring back as room. A click would then be refused with an idle aisle and accepted a minute later while an
     * unrelated order for the same intermediate happened to be in flight, which is not an answer a player can act on
     * (M20 review fix). Measured against the click alone, the question is the player's own cap and nothing else.
     * <p>
     * {@link Long#MAX_VALUE} when no rule governs the key, at the cost of a single map lookup.
     */
    public long productionRoomFor(ItemKey key) {
        Objects.requireNonNull(key, "key");
        Optional<StockRule<ItemKey>> rule = stockRules().ruleFor(key);
        if (rule.isEmpty())
            return Long.MAX_VALUE;
        return rule.get().headroom(stock.count(key), inbound(key), 0L);
    }

    /**
     * What the open requests still owe, per item key, in <b>one</b> pass over the queue.
     * <p>
     * For callers that need {@link #availableStock} for many keys at once (a warehouse terminal's stock snapshot,
     * {@code warehouse-system.md} §3.4.1): pass an entry of this map as the {@code openRequestRemaining} of
     * {@code ReservationView#availableStock} instead of asking {@link #availableStock} per key, which scans the whole
     * queue every time. A key without an open request is absent (i.e. owes 0).
     */
    public Map<ItemKey, Long> remainingRequestedByKey() {
        return itemPromisedByKey();
    }

    /**
     * What the open requests still owe <b>out of the racks</b>, per item key: the remaining amounts of the stock
     * requests plus the empty containers the fill requests still need (M31, issue #21, ADR-073). A fill request's own
     * key — the filled container — is deliberately not in it: what that request promised is fluid and an empty
     * container, never a filled container from a shelf, so an item click on "Lava Bucket" is not clamped by it.
     */
    private Map<ItemKey, Long> itemPromisedByKey() {
        Map<ItemKey, Long> requested = requests.remainingByKey();
        FillLedger<ItemKey, FluidKey, RackPosition> fills = fillLedger();
        if (fills.owedEmptiesByKey().isEmpty())
            return requested;
        Map<ItemKey, Long> promised = new HashMap<>(requested);
        fills.owedEmptiesByKey().forEach((key, owed) -> promised.merge(key, owed, Long::sum));
        return Collections.unmodifiableMap(promised);
    }

    /**
     * What the open <b>production orders</b> still have to take out of the racks, per item key, in one pass over the
     * orders ({@link ProductionOrders#outstandingIngredientsByKey()}).
     * <p>
     * The companion of {@link #remainingRequestedByKey()}, and needed by the same callers for the same reason: both
     * numbers are what {@link #availableStock} subtracts, so a surface that computes an available amount for many keys at
     * once has to subtract both or it advertises items that are already promised. A plan holds that promise open for the
     * whole chain rather than for one crane trip, which is what made the difference visible (M20 review fix).
     */
    public Map<ItemKey, Long> outstandingIngredientsByKey() {
        return productionOrders.outstandingIngredientsByKey();
    }

    /**
     * Stock of {@code key} reserved for jobs that do not serve an open request (reservations for requests are part of
     * the requests' remaining amounts, which {@link #availableStock} subtracts on its own).
     */
    public long reservedStock(ItemKey key) {
        return dispatch.reservations().reservedStockNotBackingRequests(Objects.requireNonNull(key, "key"));
    }

    /** The open retrieval requests in queue order (oldest first). */
    public List<RetrievalRequest<ItemKey, BlockPos>> openRequests() {
        return requests.requests();
    }

    public int openRequestCount() {
        return requests.openCount();
    }

    /** Whether request {@code id} is open. */
    public boolean hasOpenRequest(UUID id) {
        return requests.get(Objects.requireNonNull(id, "id")).isPresent();
    }

    /** The oldest open request, which the crane serves first. */
    public Optional<RetrievalRequest<ItemKey, BlockPos>> oldestOpenRequest() {
        return requests.oldestOpen();
    }

    /** The open requests for the output station at {@code outputPos}, oldest first. */
    public List<RetrievalRequest<ItemKey, BlockPos>> requestsFor(BlockPos outputPos) {
        return requests.requestsFor(outputPos);
    }

    /** Items the open requests for the output station at {@code outputPos} still wait for. */
    public long requestedFor(BlockPos outputPos) {
        return requests.remainingFor(outputPos);
    }

    /** Items of the open requests for the output station at {@code outputPos} that were already delivered. */
    public long deliveredFor(BlockPos outputPos) {
        long delivered = 0;
        for (RetrievalRequest<ItemKey, BlockPos> request : requests.requestsFor(outputPos))
            delivered += request.delivered();
        return delivered;
    }

    /**
     * Server: {@code amount} items of request {@code id} were dropped into its output buffer. A request is removed
     * once nothing remains.
     *
     * @return the amount counted towards the request (0 for an unknown id)
     */
    public int deliverRequest(UUID id, int amount) {
        int counted = requests.deliver(id, amount);
        if (counted > 0) {
            setChanged();
            markChunkKeepDirty(); // M19: a delivered request may have been the last thing to do
        }
        return counted;
    }

    /**
     * Server: gives back {@code share} items of request {@code id} that one asker no longer wants, without counting
     * them as delivered — how a terminal's list order is given up (issue #24, ADR-062).
     * <p>
     * Repeated requests for one key and destination merge into one request that keeps its id (ADR-020), so a list
     * order's portion can share an id with a player's own click or with the terminal's other order. Cancelling the
     * whole request took everybody else's amount down with it; reducing it by the order's own share leaves theirs as it
     * was. The request keeps its queue position, and only when nothing remains is it removed and a crane job serving
     * it cancelled, exactly as for {@link #cancelRequest}: a crane already carrying its items then takes them back
     * into storage. While something remains, a crane job planned for the larger amount that has not picked yet is
     * cancelled and planned again for what is left, so the share given back stays in the racks; a crane already
     * carrying items of the request delivers them, and they count towards what is left.
     *
     * @param share the asker's own outstanding amount; nothing happens for less than 1 or an unknown id
     */
    public void reduceRequestShare(UUID id, int share) {
        reduceRequestShare(id, share, 0);
    }

    /**
     * {@link #reduceRequestShare(UUID, int)} for a share of which {@code producing} items the request waits for from
     * production the asker's own portion started (issue #24 review fix). That part of the production promise is given
     * back first ({@link ProductionOrders#reducePromise}): the production order runs on and its result lands in stock,
     * but it no longer owes the request those items, so a later shortfall takes nothing off whoever is left in it — a
     * player's click merged into the portion keeps its amount.
     *
     * @param producing the made part of {@code share}, {@code 0..share}
     */
    public void reduceRequestShare(UUID id, int share, int producing) {
        Objects.requireNonNull(id, "id");
        if (level == null || level.isClientSide || share < 1)
            return;
        if (producing > 0 && productionOrders.reducePromise(id, Math.min(producing, share)) > 0)
            setChanged();
        reduceRequest(id, share);
    }

    /**
     * {@link #reduceRequestShare(UUID, int, int)} for an asker that knows the <b>root production order</b> its own share
     * started (issue #45, ADR-081): a Schematicannon Requester. The made part comes off the promise of that one order
     * ({@link ProductionOrders#reducePromiseOf}) and never off another: the oldest-first walk of the three-argument form
     * could strip a merged player's earlier root, whose items would then fall short when the requester's production
     * does. Nothing is cancelled: the order runs on and its result lands in stock.
     *
     * @param producing the made part of {@code share}, {@code 0..share}
     * @param ownRoot   the root order the asker's share started; empty takes nothing off any promise
     */
    public void reduceRequestShare(UUID id, int share, int producing, Optional<UUID> ownRoot) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownRoot, "ownRoot");
        if (level == null || level.isClientSide || share < 1)
            return;
        if (producing > 0 && ownRoot.isPresent()
                && productionOrders.reducePromiseOf(ownRoot.get(), id, Math.min(producing, share)) > 0)
            setChanged();
        reduceRequest(id, share);
    }

    /** Server: removes request {@code id}; a crane job serving it is cancelled. */
    public Optional<RetrievalRequest<ItemKey, BlockPos>> cancelRequest(UUID id) {
        Optional<RetrievalRequest<ItemKey, BlockPos>> cancelled = requests.cancel(id);
        if (cancelled.isPresent()) {
            setChanged();
            onRequestsGone(List.of(cancelled.get())); // marks the chunk hold dirty (M19)
        }
        return cancelled;
    }

    private static int configuredMaxOpenRequests() {
        return Math.max(RequestQueue.MIN_OPEN_REQUESTS, WareworksConfig.maxOpenRequests());
    }

    // --- clipboard orders (M23, issue #19, ADR-036) ----------------------------------------------------------------

    /**
     * Server: from a terminal — "I have a clipboard order now, look in on me", and since issue #24 the same for its
     * craft order, the crafting panel's Fetch: the terminal's own hooks cover both orders, so nothing here tells them
     * apart (ADR-062).
     * <p>
     * It is a hint and not a registration: the set is rebuilt from the world
     * ({@link #refreshListTerminals(WarehouseLayout)}), so a terminal that never calls this is found by the next
     * membership change anyway, and one that calls it without an order drops straight out again. That is what makes
     * the feature survive every order of block entity loading without a second saved list.
     */
    public void onListOrderStarted(BlockPos terminalPos) {
        if (terminalPos == null || level == null || level.isClientSide)
            return;
        listTerminalsDirty = true;
        // Due at once: the first pass of a fresh order belongs to the tick the player pressed Fetch in, not to the
        // next walk, so the crane is on its way while they are still looking at the screen.
        nextListTick = Long.MIN_VALUE;
    }

    /**
     * Looks in on the terminals that are working a list order off: a clipboard order ({@code docs/warehouse-system.md}
     * §3.4.4) or a craft order (§3.4.5, issue #24), which the terminal's own hooks run side by side.
     * <p>
     * Each terminal decides for itself whether a top-up pass is due and what it costs; this walk is one block entity
     * lookup per <b>known</b> list terminal, at most {@value #MAX_LIST_TERMINALS} of them and only every
     * {@value #LIST_WALK_INTERVAL_TICKS} ticks. A warehouse with no clipboard order in it does nothing at all here,
     * which is the whole reason the set exists.
     */
    private void tickListOrders(long now) {
        if (listTerminalsDirty) {
            listTerminalsDirty = false;
            refreshListTerminals(layout);
        }
        if (listTerminals.isEmpty())
            return;
        // A copy, because a pass may finish an order and take its terminal out of the set.
        for (BlockPos pos : List.copyOf(listTerminals)) {
            // An unloaded position is dropped without being looked at: resolving a block entity there would load the
            // chunk synchronously, which is exactly what this walk must never do (M23 review fix). The entry comes
            // back on the membership change a chunk load fires, so nothing is lost.
            if (!level.isLoaded(pos)) {
                listTerminals.remove(pos);
                continue;
            }
            WarehouseTerminalBlockEntity terminal = level.getBlockEntity(pos) instanceof WarehouseTerminalBlockEntity be
                    ? be : null;
            if (terminal == null || terminal.isRemoved() || !terminal.tickListOrder(now))
                listTerminals.remove(pos);
        }
    }

    /**
     * Rebuilds {@link #listTerminals} from the warehouse's own output-style members: every loaded terminal of this
     * warehouse that really has an open list order (a clipboard order or a craft order), in aisle order and bounded by
     * {@value #MAX_LIST_TERMINALS}.
     * <p>
     * It resolves one block entity per <b>loaded</b> output station, which is why it runs on a dirty flag rather than on
     * a cadence. An unloaded position is skipped rather than resolved: a member record survives a chunk unload on
     * purpose ({@code WarehouseStationBlockEntity#remove}), so without that check one block placed in the aisle would
     * force-load every unloaded output-station chunk of the warehouse (M23 review fix). A chunk load fires a membership
     * change of its own, which is what brings the terminal back into the set.
     */
    private void refreshListTerminals(@Nullable WarehouseLayout current) {
        listTerminals.clear();
        if (current == null || level == null || level.isClientSide)
            return;
        for (LocationRecord record : membership.records(LocationKind.OUTPUT)) {
            if (listTerminals.size() >= MAX_LIST_TERMINALS)
                return;
            BlockPos pos = current.rackPos(record.position());
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseTerminalBlockEntity terminal
                    && terminal.hasOpenListOrder())
                listTerminals.add(pos.immutable());
        }
    }

    /**
     * A delivery into a <b>package door</b> (issue #40, owner decision E11): the address order of a package-mode
     * terminal that sent boxes there learns that they arrived, which its own buffer never sees. The terminals that run
     * an order are the known list terminals, so this is at most {@value #MAX_LIST_TERMINALS} block entity lookups, and
     * none at all while no terminal of this warehouse has an order. A terminal that is not loaded misses the credit: its
     * order then finds the request gone and the box no longer in stock at its next pass, and counts it as taken.
     */
    private void creditPackageDoorDelivery(UUID requestId, int counted) {
        if (listTerminalsDirty && PackageModeGate.enabled()) {
            listTerminalsDirty = false;
            refreshListTerminals(layout);
        }
        boolean unloadedTerminal = false;
        for (BlockPos pos : listTerminals) {
            if (!level.isLoaded(pos)) {
                unloadedTerminal = true;
                continue;
            }
            if (level.getBlockEntity(pos) instanceof WarehouseTerminalBlockEntity terminal
                    && terminal.creditPackageDoorDelivery(requestId, counted, level.getGameTime())) {
                listTerminalsDirty = true;
                return;
            }
        }
        // Review fix (2026-11-22): the order this delivery belongs to may sit in a terminal whose chunk is not loaded.
        // Its pass forgets a request that is no longer open and would ask for the box again, so the credit is kept
        // here until that terminal claims it at its next pass (claimPendingDoorCredits). Only in package mode and only
        // while a terminal of the aisle is unloaded; bounded in count and age, never saved.
        if (unloadedTerminal && PackageModeGate.enabled())
            pendingDoorCredits.remember(requestId, counted, level.getGameTime());
    }

    /**
     * Server, a terminal's address-order pass (issue #40): hands {@code claim} every door delivery that no loaded
     * terminal claimed when it arrived ({@link #creditPackageDoorDelivery}); a credit {@code claim} accepts is
     * forgotten, one it does not stays for another terminal until it is too old.
     */
    public void claimPendingDoorCredits(PendingDoorCredits.Claim claim) {
        if (level != null && !level.isClientSide)
            pendingDoorCredits.claim(claim, level.getGameTime());
    }

    // --- crane reports (M3) --------------------------------------------------------------------------------------

    /** Reports are accepted from the linked dock and from every other crane of this warehouse (issue #14). */
    private boolean acceptsReportsFrom(StackerCraneBlockEntity crane) {
        return level != null && !level.isClientSide && layout != null
                && (crane.getBlockPos().equals(linkedDock) || isMemberDock(crane.getBlockPos()));
    }

    /**
     * The crane picked {@code job} ({@code docs/warehouse-system.md} §7.3 {@code onPicked}): its stock reservation ends
     * (the held amount continues as transit or capacity), and a storage source is re-read at once.
     */
    public void onCranePicked(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job) {
        if (!acceptsReportsFrom(crane))
            return;
        markChunkKeepDirty(); // M19: the crane is carrying items, so the aisle has work whatever else changed
        dispatch.track(job);
        dispatch.rememberJob(crane, job);
        if (job.sourceKind() == LocationKind.STORAGE)
            refreshLocation(job.source());
        // A collect job's pick is the moment the items crossed the port's threshold, so that is where the port's counter
        // grows — and the inventory it came out of just changed, so its snapshot is read again at once rather than at the
        // next poll (M18, issue #13).
        if (job.type() == JobType.COLLECT) {
            if (job.pickedAmount() > 0
                    && level.getBlockEntity(layout.rackPos(job.source())) instanceof WarehouseOutputBlockEntity port)
                port.recordCollected(job.pickedAmount());
            // Whatever was picked, including nothing at all: a pick of 0 is the one outcome that *proves* the cached
            // snapshot wrong (the machine was emptied between the plan and the pick), and extracting through an item
            // handler fires no neighbour update, so without this the stale entry would survive until the next poll. Every
            // port that reads the same inventory is invalidated with it, or a second port would keep offering the items
            // this one just took (M18 review).
            for (RackPosition source : collections.sharing(job.source()))
                pendingCollections.addUrgent(source);
        }
    }

    /**
     * The crane dropped {@code delivered} items of {@code job} at {@code target} ({@code onDelivered}). A delivery into
     * the output station of the job's request counts towards the request (only real drops count); the reservations
     * follow the job; a storage target is re-read at once.
     *
     * @return whether the job's request (if any) is still open; false tells the crane to detach it
     */
    public boolean onCraneDelivered(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job,
            RackPosition target, int delivered) {
        if (!acceptsReportsFrom(crane))
            return true;
        Optional<UUID> requestId = job.requestId();
        if (requestId.isPresent() && job.targetKind() == LocationKind.OUTPUT) {
            Optional<RetrievalRequest<ItemKey, BlockPos>> request = requests.get(requestId.get());
            BlockPos targetPos = layout.rackPos(target);
            if (request.isPresent() && request.get().destination().equals(targetPos)) {
                int counted = deliverRequest(requestId.get(), delivered);
                // The one moment a clipboard order learns that items really arrived, which is also what ticks the
                // entry off and makes the next portion due (M23, issue #19): the physical drop into this terminal's
                // buffer. A delivery no list order was waiting for is claimed as nothing (ListOrder#credit).
                if (counted > 0 && level.getBlockEntity(targetPos) instanceof WarehouseTerminalBlockEntity terminal) {
                    if (terminal.creditListDelivery(requestId.get(), counted, level.getGameTime()))
                        listTerminalsDirty = true;
                } else if (counted > 0)
                    creditPackageDoorDelivery(requestId.get(), counted);
            }
        }
        // A supply job carries the ingredient line of a production order instead of a request (§3.5, ADR-024): this is
        // the moment an ingredient really arrived at the machine, so only a real drop counts here too. A pour trip
        // carries its tank line the same way, and what it delivered is the millibuckets poured into the station's
        // compartment, which is the unit of that line (issue #70, ADR-093): a partial pour credits what went in.
        if (requestId.isPresent() && job.targetKind() == LocationKind.PRODUCTION && delivered > 0
                && productionOrders.deliver(requestId.get(), delivered, level.getGameTime(), productionTimeoutTicks())
                        .isPresent()) {
            selectors.invalidate(); // an order that handed something over is engaged now (ADR-085)
            setChanged();
        }
        // A delivery into a fluid output (issue #77) credits nothing here: the output's own pour accounted it against its
        // pending pulses (FluidOutputBlockEntity#cranePour).
        dispatch.track(job);
        dispatch.rememberJob(crane, job);
        if (job.targetKind() == LocationKind.STORAGE)
            refreshLocation(target);
        // Items that came into the warehouse and were really stored: the one arrival a production order may count as its
        // machine's product (M15 part 2). Reported after the snapshot, so the stock index and the order agree within the
        // same tick.
        // Both arrivals count (JobType#bringsItemsIn, M18, issue #13): a restock order that ordered 32 planks and now
        // collects them out of the crafter's output chest has to see its product arrive, or it times out and the safety
        // stop fires for no reason. This single line is what makes "collecting closes the production loop" true rather
        // than decorative.
        // Package mode's drain (issue #40, review fix): a loose item that left an input is booked against what the drain
        // rule still lets through, before an order is credited with the same arrival (PackageModeDrain#consume).
        if (job.type().bringsItemsIn() && delivered > 0 && (job.targetKind() == LocationKind.STORAGE
                || job.targetKind() == LocationKind.OUTPUT) && PackageModeGate.enabled()
                && !PackageModeGate.isPackage(job.key()))
            packageDrain.consume(productionOrders.view(), job.key(), delivered, this::emptyContainerOf);
        if (job.type().bringsItemsIn() && job.targetKind() == LocationKind.STORAGE && delivered > 0) {
            // A Recipe Selector order counts only what came out of its own return input (ADR-085, design §3.5), so the
            // store job says where from; a collected arrival never completes one.
            Optional<RackPosition> source = job.type() == JobType.STORE ? Optional.of(job.source()) : Optional.empty();
            // The empty bucket of a selector station's fluid cell, back through its return input, is no product.
            if (source.filter(input -> selectors.returnedContainer(input, job.key())).isPresent())
                discountStockRise(job.key(), delivered);
            else
                onResultStored(job.key(), delivered, source);
        }
        // Fluid a crane collected out of a Fluid Intake and pumped into a bay: the one arrival a fluid order counts
        // (issue #82, ADR-096 D2), by the fluid's identity and in millibuckets. A reclaim out of a Fluid Output is
        // another job type and never reaches this; the job still serves no request (ADR-094 D2).
        if (job.type() == JobType.TANK_COLLECT && job.sourceKind() == LocationKind.FLUID_INPUT
                && job.targetKind() == LocationKind.STORAGE && delivered > 0)
            onFluidResultStored(job, delivered);
        // A filled container the warehouse itself puts back on a shelf, the leftover of a fill, retrieve or supply trip
        // (ADR-089 amendment), is nobody's product: its rise of the stock level completes no production order. Without
        // this the bucket kept off the bay because an order awaits it would complete that very order. It can still
        // serve a waiting request from the shelf.
        // A pour trip's fluid pumped back into a bay is millibuckets, not buckets on a shelf (issue #70): no stock rise.
        if (!job.type().bringsItemsIn() && job.type() != JobType.RELOCATE && !job.type().carriesFluid()
                && job.targetKind() == LocationKind.STORAGE && delivered > 0 && FluidContainers.carriesFluid(job.key()))
            discountStockRise(job.key(), delivered);
        // The mirror image: items the warehouse handed over through an accepting port instead of storing them (M17).
        // onResultStored above is deliberately not reached by them — a product diverted out was never stored, so no
        // restock order may count it, and ADR-027's safety stop is what catches the rule that keeps ordering.
        if (job.type() == JobType.STORE && job.targetKind() == LocationKind.OUTPUT && delivered > 0) {
            if (level.getBlockEntity(layout.rackPos(target)) instanceof WarehouseOutputBlockEntity port)
                port.recordExport(delivered);
            // The one exception (ADR-085, review fix): a Recipe Selector order whose product came back through its own
            // return input and went straight on to a diversion or an overflow port was made all the same. Only such
            // orders are credited, and nothing is counted towards the stock level, which never saw these items.
            onSelectorResultDiverted(job.key(), delivered, job.source());
        }
        // A Warehouse Optimizer counts what its trips really put down (issue #46), and only that: onResultStored above is
        // not reached by a relocation (JobType#bringsItemsIn), so no production order is credited with a moved item.
        if (job.type() == JobType.RELOCATE && delivered > 0 && optimizerOrders.onDelivered(job.id(), delivered))
            setChanged();
        return requestId.map(this::hasOpenJobOwner).orElse(true);
    }

    /**
     * The crane exchanged {@code amount} containers of {@code formerKey} at {@code target} for the item {@code job} now
     * carries ({@code onCraneExchanged}, M30, issue #21, D14): a filled container went into a fluid bay's tank and the
     * crane is carrying the empty container away.
     * <p>
     * <b>Two things, and deliberately nothing else.</b> The reservations follow the job, which now holds another key —
     * with no request after a drain, and still with its fill request after the fill of a fill trip (M31, issue #21),
     * whose containers count towards that request only ({@code Reservation.Kind#FILLING}) — and the bay is re-read at
     * once — not for its items, of which it has none, but because this is
     * the path on which a location's store settings are refreshed, and an unfiltered bay that was empty before this
     * exchange has just learned which fluid it holds.
     * <p>
     * What must <b>not</b> happen here is the reason this is a report of its own rather than an
     * {@link #onCraneDelivered} with a delivered amount: that method credits {@code onResultStored} for every job that
     * brings items in and delivered into a {@link LocationKind#STORAGE} location, so an exchange routed through it would
     * credit a restock order with a filled container that was never stored, while the stock index showed none of it and
     * ADR-027's safety stop fired for no reason. {@code formerKey} and {@code amount} are therefore the report of what
     * happened and not an instruction to count anything — the same shape {@code onCraneJobAborted}'s reason has.
     */
    public void onCraneExchanged(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job,
            RackPosition target, ItemKey formerKey, int amount) {
        if (!acceptsReportsFrom(crane))
            return;
        dispatch.track(job);
        dispatch.rememberJob(crane, job);
        refreshLocation(target);
    }

    /** The crane's leftovers have a new target: the reservations move with them. */
    public void onCraneRerouted(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job) {
        if (acceptsReportsFrom(crane)) {
            dispatch.track(job);
            dispatch.rememberJob(crane, job);
        }
    }

    /** Everything picked was delivered: release the job's reservations. */
    public void onCraneJobFinished(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job) {
        if (acceptsReportsFrom(crane)) {
            onRelocationEnded(job);
            dispatch.release(job.id());
            dispatch.forgetJob(crane);
            markChunkKeepDirty(); // M19: the job is done, so the aisle may be idle now
        }
    }

    /** The crane gave up the job with nothing held ({@code onJobAborted}): release it; requests keep their amount. */
    public void onCraneJobAborted(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job,
            AbortReason reason) {
        if (acceptsReportsFrom(crane)) {
            onRelocationEnded(job);
            dispatch.release(job.id());
            dispatch.forgetJob(crane);
            markChunkKeepDirty(); // M19
        }
    }

    /**
     * The crane lost the job with its block (broken: the head dropped its items; cleared by a command): release its
     * reservations; a request keeps its remaining amount ({@code docs/warehouse-system.md} §8).
     */
    public void onCraneJobLost(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job) {
        if (acceptsReportsFrom(crane)) {
            onRelocationEnded(job);
            dispatch.release(job.id());
            dispatch.forgetJob(crane);
            markChunkKeepDirty(); // M19
        }
    }

    /**
     * Whether the crane must not pour the {@code amount} containers it brought to the fluid bay at {@code bay} (ADR-089
     * amendment): something {@linkplain #awaitsAsItem awaits them as an item} <b>and</b> there is a place that keeps
     * them one, a shelf or for a store or collect trip an input. Without such a place a bay ranks ahead of every port
     * and output ({@code JobPlanner#planReroute}), so they are poured here.
     */
    public boolean keepsOffFluidBay(StackerCraneBlockEntity crane, TransportJob<ItemKey, RackPosition> job,
            RackPosition bay, int amount) {
        return acceptsReportsFrom(crane) && awaitsAsItem(job.key())
                && dispatch.hasPlaceKeepingItem(level, layout, crane, job, bay, amount);
    }

    /**
     * A new target for {@code amount} items left in the crane's head ({@code planReroute}, §8); empty to hold them.
     * {@code failedTarget} (the target that just failed) is excluded; {@code null} for a hold retry. For a pour trip
     * (issue #70, ADR-093) {@code amount} is the millibuckets left in the crane's tank, and the only target is a bay that
     * takes all of them back ({@code JobPlanner#planPourReroute}); never the item ladder.
     */
    public Optional<RerouteTarget<RackPosition>> planReroute(StackerCraneBlockEntity crane,
            TransportJob<ItemKey, RackPosition> job, @Nullable RackPosition failedTarget, int amount) {
        if (!acceptsReportsFrom(crane))
            return Optional.empty();
        return dispatch.planReroute(level, layout, crane, job, failedTarget, amount);
    }

    // --- ticking -------------------------------------------------------------------------------------------------

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide || isVirtual())
            return;
        long now = level.getGameTime();
        if (relinkRequested || now >= nextRelinkTick)
            relink(now);
        // The traffic pass of this tick, if no crane of the warehouse has run it yet (issue #14): before the dispatch,
        // so a crane that is given a job here is judged with everybody else in the next one.
        if (traffic.active())
            traffic.ensurePass(now);
        // Before the layout guard on purpose: an aisle that just lost its dock (or came back from a save without one)
        // still has to let its chunks go.
        if (chunkKeepDirty || now >= chunkKeepRecheckTick
                || chunkKeepConfigGeneration != AisleChunkTickets.configGeneration())
            evaluateChunkKeep(now);
        if (layout == null)
            return;
        if (membership.isDirty()) {
            processMembership(layout);
            // A fluid output that loaded before it was a member could not register its demand id (issue #77).
            fluidDemandsRebuildPending = true;
        }
        if (stockRulesRefreshPending) {
            stockRulesRefreshPending = false;
            refreshAllStockRules();
        }
        if (fluidDemandsRebuildPending) {
            fluidDemandsRebuildPending = false;
            rebuildFluidDemands();
        }
        // After the membership pass, so a home point placed in this very tick is already a member when it is judged.
        if (homePointsRefreshPending) {
            homePointsRefreshPending = false;
            refreshHomePoints();
        }
        drainPendingSnapshots();
        if (!productionOrders.isEmpty() || selectors.any()) {
            if (!productionOrders.isEmpty() && observeProductionResults(now))
                setChanged();
            if (now >= nextProductionTick) {
                nextProductionTick = now + Math.max(1, WareworksConfig.dispatchIntervalTicks());
                tickProductionOrders(now);
            }
        }
        if (!fluidPatternMarks.isEmpty())
            settleFluidPatternMarks(now);
        if (productionOrders.isEmpty() && !storedCredits.isEmpty()) {
            // Nothing is waiting for a result any more, so an arrival credit that was never consumed is stale: keeping
            // it would suppress the first level gain of the next order for that item (M15 part 2).
            storedCredits.clear();
        }
        if (now >= nextSnapshotTick) {
            nextSnapshotTick = now + WareworksConfig.snapshotIntervalTicks();
            // As many locations as it takes to come round within controller.snapshotCycleTicks, so the cycle time of a
            // warehouse of many aisles is bounded instead of growing with it (M22). One location up to about 1200 of
            // them at the shipped defaults, which is literally what every version before M22 read.
            for (int budget = SnapshotCadence.locationsPerInterval(membership.storageCount(),
                    WareworksConfig.snapshotIntervalTicks(), WareworksConfig.snapshotCycleTicks(),
                    WareworksConfig.maxSnapshotsPerTick()); budget > 0; budget--) {
                Optional<RackPosition> next = nextRoundRobinLocation();
                if (next.isEmpty())
                    break;
                refreshLocation(next.get());
            }
        }
        tickFluidOutputPulses(now);
        tickStockKeepers(now);
        if (layout != null && now >= nextPortTick) {
            nextPortTick = now + Math.max(1, WareworksConfig.dispatchIntervalTicks());
            tickPorts(now);
        }
        // Before the dispatch on purpose: a portion a list order asks for in this tick is an ordinary request, so the
        // planner may serve it in this very tick instead of on the next one (M23, issue #19).
        if (layout != null && now >= nextListTick) {
            nextListTick = now + LIST_WALK_INTERVAL_TICKS;
            tickListOrders(now);
        }
        if (layout != null)
            dispatch.tick(level, layout, now);
    }

    /**
     * Reads at most {@code maxSnapshotsPerTick} queued inventories, urgent ones first.
     * <p>
     * A location whose rack position is not loaded is put back (M8 review fix): {@link SnapshotQueue#poll} has already
     * removed it, so dropping it here left its restored counts to the round robin, which needs up to
     * 2 · (L+1) · H · {@code snapshotIntervalTicks} to come round — minutes at the default caps (§5).
     *
     * <h2>The collect queue has the last unit of the budget to itself</h2>
     * The two queues share one budget, so an aisle with collecting ports never reads more inventories per tick than
     * one without (M18, issue #13), and storage comes first: a stale stock index is what a player's request and every
     * plan depend on. But "storage first" alone was <b>starvation</b>, not an order, from M28 on. A rack bay tells its
     * controller the moment its contents change, so every accepted transfer through a bay's handler is one
     * {@code addUrgent} — one item from a hopper is one hint. As soon as {@code maxSnapshotsPerTick} <i>distinct</i>
     * bays of an aisle change per tick (several hints for one bay already collapse, because {@link SnapshotQueue} is a
     * set), the urgent set never empties, and {@link #refreshCollection} is reached from nowhere else: a collecting
     * port would then never be read again for as long as the feeding lasts, which {@code AisleCollections} says out
     * loud is silent — an unread port collects nothing, and a port read once goes stale and makes the planner plan
     * collects whose pick returns 0. The same saturation also makes the stock index itself fall behind.
     * <p>
     * So the <b>last</b> unit of the budget belongs to {@link #pendingCollections}, and neither queue can waste it:
     * whichever queue is reserved is asked first and the other one gets the unit when it is empty. At
     * {@code maxSnapshotsPerTick = 1} there is nothing to reserve and the stock index keeps the whole budget, which is
     * the honest reading of a budget of one.
     */
    private void drainPendingSnapshots() {
        int budget = Math.max(1, WareworksConfig.maxSnapshotsPerTick());
        int reservedForCollections = budget > 1 ? 1 : 0;
        for (; budget > 0; budget--) {
            boolean collectFirst = budget <= reservedForCollections;
            boolean read = collectFirst ? drainOneCollection() || drainOneSnapshot()
                    : drainOneSnapshot() || drainOneCollection();
            if (!read)
                return; // both queues are empty
        }
    }

    /** Reads one queued storage location; {@code false} when the queue held nothing. */
    private boolean drainOneSnapshot() {
        Optional<RackPosition> next = pendingSnapshots.poll();
        if (next.isEmpty())
            return false;
        RackPosition rack = next.get();
        if (!refreshLocation(rack) && isRackUnloaded(rack))
            pendingSnapshots.addBackground(rack); // keep it queued until its chunk is loaded again
        return true;
    }

    /** Reads one queued collecting port; {@code false} when the queue held nothing. */
    private boolean drainOneCollection() {
        Optional<RackPosition> collect = pendingCollections.poll();
        if (collect.isEmpty())
            return false;
        RackPosition rack = collect.get();
        if (!refreshCollection(rack) && isCollectUnloaded(rack))
            pendingCollections.addBackground(rack); // keep it queued until its chunks are loaded again
        return true;
    }

    /**
     * Whether a collecting port's read failed only because a chunk is not loaded — the one failure that is transient, so
     * the entry is kept queued instead of waiting for the poll (the M8 review fix, applied to the collect queue).
     */
    private boolean isCollectUnloaded(RackPosition rack) {
        if (level == null || layout == null)
            return false;
        BlockPos pos = layout.rackPos(rack);
        if (!level.isLoaded(pos))
            return true;
        return level.getBlockEntity(pos) instanceof WarehouseOutputBlockEntity port && !port.isRemoved()
                && !level.isLoaded(port.attachedPos());
    }

    /** Whether the rack position of {@code rack} lies in an unloaded chunk (the one refresh failure that is transient). */
    private boolean isRackUnloaded(RackPosition rack) {
        return level != null && layout != null && !level.isLoaded(layout.rackPos(rack));
    }

    /** The next storage location of the round robin that counts its inventory itself (aliases are skipped). */
    private Optional<RackPosition> nextRoundRobinLocation() {
        for (int tries = membership.storageCount(); tries > 0; tries--) {
            Optional<RackPosition> next = membership.nextStorageLocation();
            if (next.isEmpty() || !sharedInventories.isAlias(next.get()))
                return next;
        }
        return Optional.empty();
    }


    // --- chunk loading (M19, issue #10, ADR-031) ------------------------------------------------------------------

    /**
     * The aisle re-decides its chunk hold on its next tick (M19, issue #10). Called from every place that changes what the
     * aisle has to do, from every place that changes the aisle itself, and from the crane when its state machine falls
     * back to idle — which is one tick after it reports a finished job and therefore the moment the job is really gone.
     * <p>
     * A hint, never an action: only {@link #tick()} ever calls into NeoForge's chunk API ({@link AisleChunkTickets}).
     */
    public void markChunkKeepDirty() {
        chunkKeepDirty = true;
    }

    /**
     * Gives up the hold until the work really changes (an operator's {@code /wareworks chunks release}). The chunks go in
     * the same tick and nothing is taken again for the same job, request or order — across a reload and a restart too,
     * because the flag and its fingerprint are saved (M19 review).
     */
    void giveUpChunkKeep() {
        setChunkKeepGaveUp(true, chunkWorkFingerprint(cranes()));
        chunkKeepDirty = true;
    }

    /**
     * Sets or clears the give-up flag and saves the change. Saved on purpose: the work it refuses is saved too, so a
     * flag that lived only as long as one block entity instance would let every reload and every restart take the whole
     * footprint again for work that had already proved unservable (M19 review).
     */
    private void setChunkKeepGaveUp(boolean gaveUp, long fingerprint) {
        if (chunkKeepGaveUp == gaveUp && chunkKeepFingerprint == fingerprint)
            return;
        chunkKeepGaveUp = gaveUp;
        chunkKeepFingerprint = fingerprint;
        setChanged();
    }

    /** What the goggles and the display source say about this aisle's chunk hold. */
    public ChunkKeepReason chunkKeepReason() {
        return chunkKeepReason;
    }

    /** Chunks held right now, or how many the footprint would need while the hold is refused. */
    public int chunkKeepChunks() {
        return chunkKeepChunks;
    }

    /** How many chunks this aisle's footprint covers ({@link AisleChunkSpan}); 0 without a dock. */
    public int chunkFootprintSize() {
        return chunkFootprint().length / 2;
    }

    /**
     * The chunk columns of this aisle, cached per layout instance ({@link AisleChunkSpan}). {@link #applyLayout} is the
     * only place the layout changes, and a layout is a value object that is replaced only when it really differs, so
     * identity is the right comparison and this is never recomputed per tick.
     */
    private int[] chunkFootprint() {
        if (layout == null) {
            chunkFootprintOf = null;
            chunkFootprintCache = EMPTY_FOOTPRINT;
            return chunkFootprintCache;
        }
        if (chunkFootprintOf != layout) {
            chunkFootprintOf = layout;
            chunkFootprintCache = AisleChunkSpan.networkChunks(branchSpans(layout));
        }
        return chunkFootprintCache;
    }

    /** One {@code {originX, originZ, stepX, stepZ, length}} group per aisle, for {@link AisleChunkSpan#networkChunks}. */
    private static int[] branchSpans(WarehouseLayout warehouse) {
        int[] spans = new int[warehouse.branchCount() * AisleChunkSpan.INTS_PER_BRANCH];
        for (int i = 0; i < warehouse.branchCount(); i++) {
            BranchLayout branch = warehouse.branch(i);
            int at = i * AisleChunkSpan.INTS_PER_BRANCH;
            spans[at] = branch.origin().getX();
            spans[at + 1] = branch.origin().getZ();
            spans[at + 2] = branch.heading().getStepX();
            spans[at + 3] = branch.heading().getStepZ();
            spans[at + 4] = branch.geometry().length();
        }
        return spans;
    }

    /**
     * Decides whether this aisle holds its chunks, and carries the decision out ({@link ChunkKeepDecision},
     * {@link AisleChunkTickets}). The only place that ever calls into NeoForge's chunk API.
     * <p>
     * Cost: a handful of field reads plus the one block entity lookup for the linked dock. It runs when a hook marked the
     * aisle dirty, on the deadlines the decision itself asked for, and at most every {@value #CHUNK_KEEP_RECHECK_TICKS}
     * ticks while the aisle really holds something.
     */
    private void evaluateChunkKeep(long now) {
        chunkKeepDirty = false;
        chunkKeepRecheckTick = ChunkKeepDecision.NO_RECHECK;
        chunkKeepConfigGeneration = AisleChunkTickets.configGeneration();
        if (!(level instanceof ServerLevel serverLevel) || isVirtual())
            return;
        // The default server's path, and the reason "a server that does not want this pays nothing" is literally true:
        // two map lookups instead of the ledger reads, five config reads, the dock lookup and a possible collect count.
        // A holder still gets the whole body, which is what makes switching the setting off release at once (M19 review).
        if (!WareworksConfig.chunkLoadingEnabled()) {
            AisleChunkTickets.forget(serverLevel, worldPosition);
            if (AisleChunkTickets.heldChunkCount(serverLevel, worldPosition) == 0) {
                chunkKeepReason = ChunkKeepReason.NONE;
                chunkKeepChunks = 0;
                return;
            }
        }
        boolean unclaimed = AisleChunkTickets.isUnclaimed(serverLevel, worldPosition);
        AisleChunkTickets.claim(serverLevel, worldPosition);
        int[] footprint = chunkFootprint();
        // The opt-in alone can hold nothing, so without the master switch it must not make chunkKeepWork read the world
        // for a collect count either.
        boolean collectHoldEnabled = WareworksConfig.chunkLoadingEnabled()
                && WareworksConfig.maxCollectHoldAislesPerLevel() > 0;
        List<StackerCraneBlockEntity> cranes = cranes();
        ChunkKeepDecision.Work work = chunkKeepWork(cranes, collectHoldEnabled);
        // A hold reinstated from the save cannot be judged while the dock's chunk is still away: a crane job is the one
        // kind of work only the dock knows about. Extending the hold loads it, and the next evaluation decides for real -
        // at worst one extra round for an aisle whose work is gone.
        if (unclaimed && layout != null && !level.isLoaded(dockPos()))
            work = new ChunkKeepDecision.Work(true, work.openRequests(), work.openOrders(), work.collectPending());
        boolean collectCapAllows = AisleChunkTickets.collectCapAllows(serverLevel, worldPosition);
        boolean collectCounts = collectHoldEnabled && collectCapAllows;
        if (work.any(collectCounts))
            chunkKeepIdleSince = ChunkKeepDecision.NOT_SET;
        else {
            if (chunkKeepIdleSince == ChunkKeepDecision.NOT_SET && !unclaimed)
                // A reinstated hold does not linger: the linger smooths out bursts of work, and a world that has just
                // been loaded had none.
                chunkKeepIdleSince = now;
            // Nothing to be refused for any more, so the flag goes: an aisle that gave up and then became idle would
            // otherwise keep reporting GAVE_UP for ever, because the fingerprint of an empty aisle never changes again
            // (M19 review). This is also the escape hatch for the saved flag - finished work always re-arms an aisle.
            setChunkKeepGaveUp(false, 0L);
        }
        // The re-arm needs the whole work to be visible. While the dock's chunk is away the crane job is not, and the
        // fingerprint would differ for that reason alone - which would re-arm a hold that gave up on that very job.
        // With several cranes every one of them has to be loaded (issue #14).
        if (chunkKeepGaveUp && (layout == null || cranes.size() == Math.max(1, traffic.members().size()))
                && chunkWorkFingerprint(cranes) != chunkKeepFingerprint)
            setChunkKeepGaveUp(false, 0L); // real progress, so it may hold again
        ChunkKeepDecision.Limits limits = new ChunkKeepDecision.Limits(WareworksConfig.chunkLoadingEnabled(),
                collectHoldEnabled, AisleChunkTickets.levelCapAllows(serverLevel, worldPosition), collectCapAllows,
                footprint.length / 2, WareworksConfig.maxChunksPerAisle(), WareworksConfig.chunkReleaseDelayTicks(),
                WareworksConfig.maxChunkHoldTicks());
        ChunkKeepDecision.State state = new ChunkKeepDecision.State(
                AisleChunkTickets.heldChunkCount(serverLevel, worldPosition) > 0,
                AisleChunkTickets.heldSince(serverLevel, worldPosition), chunkKeepIdleSince, chunkKeepGaveUp);
        ChunkKeepDecision.Decision decision = ChunkKeepDecision.decide(work, limits, state, now);
        applyChunkKeep(serverLevel, decision, work, footprint, cranes, now);
    }

    /**
     * What this aisle has to do, for {@link ChunkKeepDecision}. Buffered input items are deliberately <b>not</b> work: a
     * buffer cannot change while its own chunk does not tick, so it can never appear while the aisle is unloaded, and the
     * moment it is planned it becomes a crane job. As a hold reason it would let one forgotten item hold chunks forever.
     * <p>
     * The collect count is read only with the opt-in, so the default path never touches the world for it.
     */
    private ChunkKeepDecision.Work chunkKeepWork(List<StackerCraneBlockEntity> cranes, boolean collectHoldEnabled) {
        // Any crane of the warehouse with a job is work (issue #14); with one crane that is its job, as it always was.
        boolean craneJob = false;
        for (StackerCraneBlockEntity crane : cranes)
            craneJob |= crane.currentJob().isPresent();
        int collectPending = collectHoldEnabled && layout != null ? collectSources().size() : 0;
        return new ChunkKeepDecision.Work(craneJob, requests.openCount(), productionOrders.openCount(), collectPending);
    }

    /**
     * The identity of the work the aisle is doing: the crane job, the open requests and the open production orders. A
     * changed fingerprint is what re-arms a hold that gave up, so "gave up" ends on real progress and not on a timer.
     * Saved together with the flag, so the bound survives a reload and a restart.
     */
    private long chunkWorkFingerprint(List<StackerCraneBlockEntity> cranes) {
        // Order-independent inside each collection (a sum plus its count, not a positional hash), because this value is
        // saved and compared after a reload, where the queues are rebuilt from NBT: an equal set of work has to give an
        // equal fingerprint (M19 review). The ids are UUIDs, whose hashCode is stable across restarts by contract.
        long requestIds = 0;
        int requestCount = 0;
        for (RetrievalRequest<ItemKey, BlockPos> request : requests.requests()) {
            requestIds += request.id().hashCode() & 0xFFFF_FFFFL;
            requestCount++;
        }
        long orderIds = 0;
        int orderCount = 0;
        for (ProductionOrder<ItemKey, RackPosition> order : productionOrders.all()) {
            orderIds += order.id().hashCode() & 0xFFFF_FFFFL;
            orderCount++;
        }
        // Every crane's job, as a sum so the order the cranes are listed in cannot matter (issue #14). A warehouse of
        // one crane sums one job, so its saved fingerprint is the one it always was.
        int jobIds = 0;
        for (StackerCraneBlockEntity crane : cranes)
            jobIds += crane.currentJob().map(job -> job.id().hashCode()).orElse(0);
        long hash = 1125899906842597L;
        hash = 31 * hash + jobIds;
        hash = 31 * hash + requestIds;
        hash = 31 * hash + requestCount;
        hash = 31 * hash + orderIds;
        hash = 31 * hash + orderCount;
        return hash;
    }

    private void applyChunkKeep(ServerLevel serverLevel, ChunkKeepDecision.Decision decision,
            ChunkKeepDecision.Work work, int[] footprint, List<StackerCraneBlockEntity> dock, long now) {
        switch (decision.action()) {
            case TAKE, KEEP -> {
                // collectOnly: this hold exists only because a collecting port has something pending, which is what the
                // separate cap counts.
                if (!AisleChunkTickets.hold(serverLevel, worldPosition, footprint, decision.reason(), !work.hard(), now))
                    chunkKeepDirty = true; // the rest of the footprint on the next tick (bounded chunks per tick)
            }
            case RELEASE -> {
                if (decision.reason() == ChunkKeepReason.GAVE_UP) {
                    // Only the maxHoldTicks deadline reaches this with the flag still clear; an operator's release sets
                    // it and lets the chunks go itself, so the WARN below cannot claim a timeout that did not happen.
                    boolean timedOut = !chunkKeepGaveUp;
                    setChunkKeepGaveUp(true, chunkWorkFingerprint(dock));
                    if (timedOut)
                        Wareworks.LOGGER.warn("Aisle at {} held its chunks for the configured maximum without finishing "
                                + "its work and gave up; it holds again once its work really changes", worldPosition);
                }
                AisleChunkTickets.release(serverLevel, worldPosition,
                        decision.reason() == ChunkKeepReason.GAVE_UP ? AisleChunkTickets.Cause.GAVE_UP
                                : AisleChunkTickets.Cause.DECIDED);
                // A cap that no longer allows the hold is a refusal that happens to release first: it is remembered and
                // logged like any other refusal, so a lowered cap is visible rather than silent (M19 review).
                if (decision.reason() == ChunkKeepReason.GAVE_UP)
                    AisleChunkTickets.forget(serverLevel, worldPosition); // its own WARN above says all there is to say
                else
                    rememberRefusal(serverLevel, decision.reason(), footprint, now);
            }
            case REFUSE -> rememberRefusal(serverLevel, decision.reason(), footprint, now);
            case NONE -> AisleChunkTickets.forget(serverLevel, worldPosition);
        }
        int held = AisleChunkTickets.heldChunkCount(serverLevel, worldPosition);
        chunkKeepReason = decision.reason();
        // The operator's row in /wareworks chunks, kept in step with the decision itself rather than only with a refusal
        // (M21, ADR-033): a cap raised under a warehouse that then holds its chunks has to drop the row in the same
        // breath, or the listing would go on claiming it holds nothing.
        if (decision.reason() == ChunkKeepReason.TOO_MANY_CHUNKS)
            AisleChunkTickets.overCap(serverLevel, worldPosition, footprint.length / 2);
        else
            AisleChunkTickets.notOverCap(serverLevel, worldPosition);
        // The one number the goggle line is about: what is held while holding, what would be needed while refused, and
        // nothing at all when there is nothing to report (which keeps the synced summary empty on a default server).
        chunkKeepChunks = switch (decision.reason()) {
            case NONE -> 0;
            case CRANE_JOB, OPEN_REQUESTS, PRODUCTION_ORDERS, COLLECTING, RELEASING -> held;
            case AT_LEVEL_LIMIT, AT_COLLECT_LIMIT, TOO_MANY_CHUNKS, GAVE_UP -> footprint.length / 2;
        };
        // Only a real hold schedules a re-check; a refused or idle aisle waits for an event, so it costs nothing at all.
        if (held > 0)
            chunkKeepRecheckTick = Math.min(decision.recheckAtTick(), now + CHUNK_KEEP_RECHECK_TICKS);
    }

    /**
     * An aisle that wants to hold and may not: remembered for the cap wake-up while the cap is the kind that frees up
     * again, and reported once per throttle window. The two permanent refusals ({@code TOO_MANY_CHUNKS}, {@code GAVE_UP})
     * are deliberately not woken — nothing another aisle does can change them.
     * <p>
     * {@code TOO_MANY_CHUNKS} is listed for the operator all the same, with the number this warehouse would need; that
     * record is written by {@link #applyChunkKeep} on every decision, because it has to disappear again the moment the
     * warehouse is no longer over the cap (M21, ADR-033).
     */
    private void rememberRefusal(ServerLevel serverLevel, ChunkKeepReason reason, int[] footprint, long now) {
        int needed = footprint.length / 2;
        if (reason == ChunkKeepReason.AT_LEVEL_LIMIT || reason == ChunkKeepReason.AT_COLLECT_LIMIT)
            AisleChunkTickets.refuse(serverLevel, worldPosition);
        else
            AisleChunkTickets.forget(serverLevel, worldPosition);
        if (reason != ChunkKeepReason.NONE && chunkKeepRefusals.tryLog(now))
            Wareworks.LOGGER.warn("Warehouse at {} may not hold its chunks: {} (its footprint needs {} chunks, the "
                    + "limit is {})", worldPosition, reason.name(), needed, WareworksConfig.maxChunksPerAisle());
    }

    private void relink(long now) {
        relinkRequested = false;
        nextRelinkTick = now + Math.max(MIN_RELINK_INTERVAL_TICKS, WareworksConfig.geometryRefreshTicks());
        // The stock rules ride the geometry cadence: a keeper edited while this controller was unloaded is picked up
        // here at the latest, and a changed maxStockRules takes effect (AisleStockRules#setCap).
        stockRulesRefreshPending = true;
        // ... and so do the home points: a changed returnHomeIdleTicks, a rail somebody broke between the crane and
        // its home point, and a home point placed while this controller slept all reach the block within one cadence.
        homePointsRefreshPending = true;
        Direction facing = facing();
        BlockPos dockPos = worldPosition.relative(facing);
        if (!level.isLoaded(dockPos))
            return; // keep the known layout until the dock is loaded again
        StackerCraneBlockEntity inFront = level.getBlockEntity(dockPos) instanceof StackerCraneBlockEntity crane
                && !crane.isRemoved() ? crane : null;
        StackerCraneBlockEntity dock = inFront != null && inFront.facing() == facing ? inFront : null;
        // A dock facing another way belongs to no controller on this side. It is told apart from "no dock at all",
        // because otherwise the goggles say "no stacker crane in front" while the player looks straight at one.
        dockMisaligned = inFront != null && dock == null;
        dockInOtherWarehouse = false;
        if (dock == null) {
            unlinkDock();
            applyLayout(null);
            return;
        }
        // A dock that is crane 2 or later of a warehouse names its pose in that warehouse's frame. Taking it over as it
        // is would read that pose in this dock's own frame, a different block: the crane stood elsewhere in one tick
        // (issue #76). It leaves that warehouse first, which relabels it through the world blocks. While its machine is
        // still out on the rails of a warehouse that can bring it home, that warehouse sends it home and this one
        // waits; a warehouse that is gone (its controller broken while the crane was out) brings nobody home, so the
        // crane leaves at once, as a dissolved one would once taken in. A crane that stands off its own straight aisle
        // keeps its labels in the old member frame for the rest of this relink (issue #76, candidate 7, ADR-100).
        Optional<CraneMembership> member = dock.membership().filter(CraneMembership::isMember);
        if (member.isPresent()) {
            BlockPos other = member.get().controller();
            wakeController(other);
            if (!dock.parkedOnOwnDock() && bringsItHome(other, dockPos)) {
                dockInOtherWarehouse = true;
                unlinkDock();
                applyLayout(null);
                return;
            }
            dock.leaveWarehouse(true);
            // A member walked none of its own rails: scanned now, as the dock of a warehouse, so warehouseOf() below
            // reads this dock's own network and the deferred relabel can reach the block the crane stands on.
            dock.refreshGeometry();
        }
        // The call order from here on is load-bearing for a deferred leave: no return before adoptNetwork(), which
        // completes the relabel (or takes the logged fallback without a layout).
        if (linkedDock != null && !linkedDock.equals(dockPos))
            unlinkDock();
        linkedDock = dockPos.immutable();
        dock.linkController(worldPosition);
        // The pinned lines are offsets from the dock, so a dock that moved or turned describes other rails entirely.
        // Cleared before the aisles are assigned, not after, or the fresh assignment would go with them.
        if (layout != null && (!layout.dock().equals(dockPos) || layout.facing() != facing))
            branchTable.clear();
        applyLayout(warehouseOf(dock, dockPos, facing));
        // The crane drives in this controller's numbering, not in the raw scan's: the branch table pins aisle letters
        // and origin ends, so only the network the controller resolved agrees with the rack positions of a job
        // (M21, ADR-033). Handed over on every relink, which is also what a geometry change triggers. A crane that was
        // driving home on the network of a controller broken before this one is relabelled into this network first
        // (issue #76, ADR-100).
        dock.adoptNetwork(layout == null ? null : layout.network());
        // Idempotent, and it keeps a dock that was just linked (or relinked after a save) in step at once rather than
        // one tick later: without a home point this hands over nothing, which means "the dock is home" (M21, ADR-034).
        dock.setHomePoint(layout == null ? null : servingHomePoint.orElse(null));
        // Every other crane of the warehouse: who joins, who leaves, and their numbers (issue #14).
        relinkCranes(dock, dockPos, facing);
        if (layout == null)
            return;
        if (pruneRequests(layout))
            setChanged();
        // A controller placed or loaded behind a busy crane adopts its job and rebuilds the reservations.
        dispatch.adoptAll();
    }

    /**
     * Lists this warehouse's cranes after a relink and tells each one what it is (issue #14, ADR-075 §2.5): the crane
     * at the own dock is crane 1 of {@code n}, every member dock the scan found joins as crane 2, 3, ... in discovery
     * order, and a member that is no longer reached leaves — unless its machine still stands on the warehouse's rails
     * while a closed rail cut its dock off, which makes it a stranded member, or it is still at work although the
     * warehouse has no room for it any more, which keeps it until it is parked on its own dock. A warehouse of one crane
     * gives its crane no role at all, which is what keeps its saves and its behaviour exactly those of 0.17.1.
     * <p>
     * No world search: the member docks are the primary dock's own discovery, and every other read is one block entity
     * lookup per crane this warehouse has or had.
     */
    private void relinkCranes(StackerCraneBlockEntity primary, BlockPos dockPos, Direction facing) {
        WarehouseLayout current = layout;
        List<CraneMember> previous = traffic.members();
        Set<BlockPos> leaving = new HashSet<>();
        List<CraneMember> next = current == null ? List.of() : resolveCranes(primary, current, previous, leaving);
        for (CraneMember old : previous) {
            if (old.number() > 1 && !containsDock(next, old.dock()))
                loadedDock(old.dock()).filter(crane -> crane.membership()
                        .filter(frame -> frame.controller().equals(worldPosition)).isPresent())
                        .ifPresent(StackerCraneBlockEntity::leaveWarehouse);
        }
        if (!leaving.equals(leavingDocks))
            homePointsRefreshPending = true; // a crane that is leaving parks on its own dock, not on a home point
        leavingDocks = Set.copyOf(leaving);
        // A dock the scan took but the list leaves out (a parked crane the warehouse had no room for, or a new dock
        // whose place a crane stranded meanwhile keeps) must not stay an aisle block. Once the list is up to date, the
        // scan is taken again at once, and the next relink drops the dock from the rails. Once per stretch of such
        // docks, so a scan that disagrees cannot rescan on every tick.
        boolean rescan = docksLeftOut > 0 && !rescannedForLeftOut;
        rescannedForLeftOut = docksLeftOut > 0;
        if (next.size() < 2) {
            primary.setPrimaryRole(null);
            traffic.configure(current, current == null ? List.of() : List.of(CraneMember.primary(dockPos)));
            if (rescan)
                rescanWithoutLeftCranes(primary);
            return;
        }
        int count = next.size();
        if (!next.equals(previous))
            homePointsRefreshPending = true; // home points are paired with cranes, so new cranes are paired anew
        // Listed before the cranes are told, so a crane that joins finds itself linked at once.
        traffic.configure(current, next);
        primary.setPrimaryRole(CraneMembership.primary(worldPosition, dockPos, facing, count));
        for (CraneMember member : next) {
            if (member.number() == 1)
                continue;
            CraneMembership joined = new CraneMembership(worldPosition, dockPos, facing, member.siteBranch(),
                    member.siteX(), member.number(), count);
            loadedDock(member.dock()).ifPresent(crane -> {
                crane.joinWarehouse(joined, current.network());
                crane.setLeavingWarehouse(leavingDocks.contains(member.dock()));
            });
        }
        if (rescan)
            rescanWithoutLeftCranes(primary);
    }

    private void rescanWithoutLeftCranes(StackerCraneBlockEntity primary) {
        primary.refreshGeometry();
        relinkRequested = true;
    }

    /**
     * The cranes of {@code current}: the primary, then the member docks of the primary's discovery, then the stranded
     * ones. A scan that ran into an unloaded chunk may have missed a member, so the known members are kept then, as the
     * known aisles are ({@link #warehouseOf}). A dock another loaded controller already counts as its crane is left to
     * that one, so two warehouses whose rails touch never take turns stealing it.
     * <p>
     * <b>The cap counts every crane on the rails</b> ({@code aisle.maxCranesPerNetwork}): stranded members keep their
     * places, because their machines still stand on the warehouse's rails, and only the room left is given to the docks
     * the scan found. A crane the warehouse has no room for any more — the cap was lowered — is never dropped while its
     * machine is out on the rails: it stays listed, takes no new job and drives home ({@link #leavingDocks}), and leaves
     * once it is parked on its own dock. Its dock is still an aisle block of the warehouse (the scan keeps listed docks,
     * {@code RailGraph.CellProbe#listedDock}), so it can get there under the gate. A crane whose dock the scan no longer
     * takes at all (the off switch) stays as a stranded member, an obstacle with its claim, until it stands on its dock.
     *
     * @param leaving filled with the docks of cranes that are kept only until they are parked
     */
    private List<CraneMember> resolveCranes(StackerCraneBlockEntity primary, WarehouseLayout current,
            List<CraneMember> previous, Set<BlockPos> leaving) {
        List<CraneMember> next = new ArrayList<>();
        next.add(CraneMember.primary(current.dock()));
        docksLeftOut = 0;
        int maxCranes = WareworksConfig.maxCranesPerNetwork();
        if (maxCranes <= 1 && !anyAtWork(previous))
            return next; // the off switch: one crane per warehouse, every other dock a wall
        Heading heading = Headings.of(current.facing());
        Optional<RailNetwork> scan = primary.discoveredNetwork()
                .filter(found -> !found.reachedUnloadedChunk())
                .filter(found -> found.geometry().firstBranch().heading() == heading);
        List<BlockPos> found = new ArrayList<>();
        if (scan.isPresent()) {
            for (DockSite site : scan.get().memberDocks())
                found.add(current.dock().offset(site.dx(), 0, site.dz()));
        } else {
            for (CraneMember old : previous) {
                if (old.number() > 1 && !old.stranded())
                    found.add(old.dock());
            }
        }
        // Stranded members first: their places are taken whatever the scan found.
        List<CraneMember> stranded = new ArrayList<>();
        for (CraneMember old : previous) {
            if (old.number() > 1 && !found.contains(old.dock()) && stillStranded(current, old))
                stranded.add(old);
        }
        Map<BlockPos, int[]> sites = new LinkedHashMap<>();
        for (BlockPos dock : found) {
            // A dock broken since the last scan is gone at once, not one scan later.
            if (level.isLoaded(dock) && loadedDock(dock).isEmpty())
                continue;
            Optional<int[]> site = current.aislePositionOf(dock, Direction.Axis.X);
            if (site.isPresent() && !ownedElsewhere(dock) && !hasControllerOfItsOwn(dock))
                sites.put(dock, site.get());
        }
        // The room left goes to the cranes the warehouse already has first, then to new docks, each in scan order.
        int room = Math.max(0, maxCranes - 1 - stranded.size());
        Set<BlockPos> placed = new HashSet<>();
        for (boolean listed : new boolean[] {true, false}) {
            for (BlockPos dock : sites.keySet()) {
                if (room > 0 && containsDock(previous, dock) == listed) {
                    placed.add(dock);
                    room--;
                }
            }
        }
        for (Map.Entry<BlockPos, int[]> entry : sites.entrySet()) {
            BlockPos dock = entry.getKey();
            if (!placed.contains(dock)) {
                if (!containsDock(previous, dock) || parkedNow(dock)) {
                    docksLeftOut++;
                    continue;
                }
                leaving.add(dock); // no room any more, but still at work: it goes home first
            }
            next.add(new CraneMember(next.size() + 1, dock, entry.getValue()[0], entry.getValue()[1], false));
        }
        for (CraneMember old : stranded)
            next.add(new CraneMember(next.size() + 1, old.dock(), old.siteBranch(), old.siteX(), true));
        for (CraneMember old : previous) {
            if (old.number() > 1 && !containsDock(next, old.dock()) && atWorkOnTheRails(current, old)) {
                next.add(new CraneMember(next.size() + 1, old.dock(), old.siteBranch(), old.siteX(), true));
                leaving.add(old.dock());
            }
        }
        return next;
    }

    /** Whether the loaded crane at {@code dock} is parked on its own dock; a dock whose chunk is away counts as busy. */
    private boolean parkedNow(BlockPos dock) {
        return level.isLoaded(dock) && loadedDock(dock).map(StackerCraneBlockEntity::parkedOnOwnDock).orElse(true);
    }

    /**
     * Whether any crane of this warehouse but the first may still be out on the rails: a loaded one not parked on its
     * dock, or one whose chunk is away, which nobody can see.
     */
    private boolean anyAtWork(List<CraneMember> members) {
        for (CraneMember member : members) {
            if (member.number() < 2)
                continue;
            if (!level.isLoaded(member.dock()))
                return true;
            if (loadedDock(member.dock()).filter(crane -> crane.membership()
                    .filter(frame -> frame.controller().equals(worldPosition)).isPresent())
                    .filter(crane -> !crane.parkedOnOwnDock()).isPresent())
                return true;
        }
        return false;
    }

    /**
     * Whether a member the scan no longer takes, and that is not stranded, still has its machine out on this
     * warehouse's rails: then it is kept, as an obstacle that gets no job, until it is parked on its own dock (ADR-075
     * §2.5). A dock another warehouse took over, a machine that is not on these rails and a parked one let it go.
     */
    private boolean atWorkOnTheRails(WarehouseLayout current, CraneMember old) {
        Optional<StackerCraneBlockEntity> loaded = loadedDock(old.dock());
        if (loaded.isEmpty() || ownedElsewhere(old.dock()))
            return false;
        StackerCraneBlockEntity crane = loaded.get();
        if (crane.membership().filter(frame -> frame.controller().equals(worldPosition)).isEmpty()
                || crane.parkedOnOwnDock())
            return false;
        return machineOnTheRails(current, crane);
    }

    /**
     * Whether a member this warehouse no longer reaches stays linked as a stranded crane (ADR-075 §2.5): its machine
     * still stands on the warehouse's rails while the block its dock faces is no aisle block of the warehouse any more
     * — a rail closed or broken between them. A member whose chunk is not loaded stays as it was, as an obstacle; a
     * dock that still faces an aisle block was left out by the cap ({@link #atWorkOnTheRails} keeps it while it works).
     */
    private boolean stillStranded(WarehouseLayout current, CraneMember old) {
        if (!level.isLoaded(old.dock()))
            return true; // its chunk is away: it stays what it was, an obstacle with its last known claim
        Optional<StackerCraneBlockEntity> loaded = loadedDock(old.dock());
        if (loaded.isEmpty())
            return false; // the dock was broken
        StackerCraneBlockEntity crane = loaded.get();
        if (crane.membership().filter(frame -> frame.controller().equals(worldPosition)).isEmpty())
            return false;
        if (current.aislePositionOf(old.dock().relative(crane.facing()), Direction.Axis.X).isPresent())
            return false;
        return machineOnTheRails(current, crane);
    }

    /** Whether the block {@code crane}'s machine stands on is an aisle block of {@code current}. */
    private static boolean machineOnTheRails(WarehouseLayout current, StackerCraneBlockEntity crane) {
        WarehouseLayout frame = crane.warehouse();
        CranePose pose = crane.craneState().pose();
        net.minecraft.world.phys.Vec3 offset = frame.railOffset(pose.branch(), Math.round(pose.x()));
        BlockPos machine = frame.dock().offset((int) Math.round(offset.x), 0, (int) Math.round(offset.z));
        return current.aislePositionOf(machine, Direction.Axis.X).isPresent();
    }

    /** Whether a loaded dock at {@code dock} is a crane of another loaded controller that lists it. */
    private boolean ownedElsewhere(BlockPos dock) {
        Optional<CraneMembership> frame = loadedDock(dock).flatMap(StackerCraneBlockEntity::membership);
        if (frame.isEmpty() || frame.get().controller().equals(worldPosition))
            return false;
        BlockPos other = frame.get().controller();
        return level.isLoaded(other) && level.getBlockEntity(other) instanceof WarehouseControllerBlockEntity controller
                && !controller.isRemoved() && controller.isLinkedTo(dock);
    }

    /**
     * Whether the loaded dock at {@code dock} has a controller of its own behind it: then it is a warehouse by itself,
     * as the scan of a fresh dock says ({@code RailNetworkScan#hasOwnController}), even while the scan this warehouse
     * reads is older than that controller. A member it already was leaves (or goes home first, if it is at work), so
     * two controllers never take turns at one dock (issue #76).
     */
    private boolean hasControllerOfItsOwn(BlockPos dock) {
        return loadedDock(dock).filter(crane -> RailNetworkScan.hasOwnController(level, dock, crane.facing()))
                .isPresent();
    }

    /**
     * Whether the warehouse whose controller stands at {@code controller} will bring the crane of {@code dock} home: a
     * controller that is not this one and still lists the dock, or one whose chunk is away (it may, once loaded). A
     * broken controller brings nobody home.
     */
    private boolean bringsItHome(BlockPos controller, BlockPos dock) {
        if (controller.equals(worldPosition))
            return false;
        if (!level.isLoaded(controller))
            return true;
        return level.getBlockEntity(controller) instanceof WarehouseControllerBlockEntity other && !other.isRemoved()
                && other.listsCrane(dock);
    }

    /** Asks the loaded controller at {@code pos}, if there is one, to relink on its next tick. */
    private void wakeController(BlockPos pos) {
        if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseControllerBlockEntity other
                && !other.isRemoved())
            other.requestRelink();
    }

    private Optional<StackerCraneBlockEntity> loadedDock(BlockPos pos) {
        if (level == null || level.isClientSide || !level.isLoaded(pos))
            return Optional.empty();
        return level.getBlockEntity(pos) instanceof StackerCraneBlockEntity crane && !crane.isRemoved()
                ? Optional.of(crane) : Optional.empty();
    }

    private static boolean containsDock(List<CraneMember> members, BlockPos dock) {
        for (CraneMember member : members) {
            if (member.dock().equals(dock))
                return true;
        }
        return false;
    }

    /**
     * The warehouse this controller serves right now: the branches the dock discovered, with their pinned letters and
     * origin ends ({@link BranchTable}).
     * <p>
     * <b>An incomplete scan never reshapes a warehouse.</b> A discovery that ran into a chunk that is not loaded may
     * have found less than there is, and a shorter network would renumber positions — so the branches the controller
     * already knows are kept, exactly as the dock keeps its own aisle length in that case
     * ({@code AisleGeometry#scannedLength}). Renumbering must never be caused by a chunk boundary.
     */
    private WarehouseLayout warehouseOf(StackerCraneBlockEntity dock, BlockPos dockPos, Direction facing) {
        AisleGeometry own = dock.geometry();
        Heading heading = Headings.of(facing);
        NetworkGeometry discovered = dock.discoveredNetwork()
                .filter(scan -> !scan.reachedUnloadedChunk())
                // A scan taken while the dock faced another way describes another warehouse: every branch of it is
                // measured from that heading, so adopting it would name other blocks under the same addresses. The
                // dock re-scans on the tick after a facing change; until then the branches this controller knows are
                // the ones that match the world.
                .filter(scan -> scan.geometry().firstBranch().heading() == heading)
                .map(RailNetwork::geometry)
                .orElseGet(() -> keptNetwork(own, facing));
        BranchTable.Assignment assignment = branchTable.assign(discovered.withHeight(own.height()), aisleLetter());
        return WarehouseLayout.of(dockPos, facing, assignment.network(), Optional.of(aisleLetter()))
                .withBranchLetters(assignment.letters());
    }

    /**
     * What a partial scan falls back to: the branches this controller already knows, or the dock's own aisle.
     * <p>
     * The kept branches are <b>cut back to the aisle length the dock itself confirmed</b>
     * ({@link RailNetwork#resolveFirstBranchLength}, the narrow flag). Keeping them verbatim froze the first aisle's
     * old length for as long as anything the walk looked at was unloaded — a rack column beside the surviving part of
     * the aisle is enough — and the crane then planned routes, answered {@code canDrive} and parked against rails that
     * a player had broken. The broad flag is the right reason not to <b>reshape</b> a warehouse, because a shorter scan
     * renumbers; it is not a reason to keep a length that a loaded block has already disproved
     * ({@link NetworkGeometry#withFirstBranchLength} renumbers nothing, M21 review fix).
     * <p>
     * Only that one aisle is shortened. A loaded block at the far end of the aisle at the dock says nothing about the
     * other aisles, so the side aisles of a comb keep their addresses and their stock even when the main run under them
     * got shorter; one the shorter run really disconnects says on its own blocks that the crane cannot reach it
     * ({@link AisleAssignment.State#UNREACHABLE}), which is what M22 made the answer for a loose aisle everywhere.
     */
    private NetworkGeometry keptNetwork(AisleGeometry own, Direction facing) {
        WarehouseLayout known = layout;
        if (known != null && known.branchCount() > 1 && known.facing() == facing)
            return known.network().withFirstBranchLength(own.length());
        return NetworkGeometry.of(own, Headings.of(facing));
    }

    private void applyLayout(@Nullable WarehouseLayout next) {
        WarehouseLayout previous = layout;
        status = statusOf(next);
        if (Objects.equals(previous, next)) {
            if (next != null)
                WarehouseRegistry.register(level, worldPosition, next); // idempotent; repairs a lost entry
            return;
        }
        layout = next;
        // M19: a changed (or lost) aisle is a changed (or empty) chunk footprint. Deliberately below the early return
        // above: an unchanged layout - which is what every periodic re-link check finds - changes nothing to decide.
        markChunkKeepDirty();
        // Every door's rack position and address may have changed with it (M27, ADR-065 D9).
        doors.markDirty();
        if (next == null) {
            WarehouseRegistry.unregister(level, worldPosition);
            // The keepers lose their warehouse, so they stop calling for items. Their world positions come from the
            // layout that is being taken away. A real loss of the aisle on a loaded controller, never an unload.
            clearAllKeeperRuleStates(previous);
            // The home points lose their warehouse, so their lamps go out and nothing claims to be a crane's home.
            clearAllHomePointStates();
            clearAllProductionStops();
            clearAisleState(); // no aisle, no locations, no output stations to deliver to
            // The rule counts are derived and refreshed only by the rule tick, which does not run without a layout, so
            // they would otherwise keep judging a warehouse that is gone (issue #32). The copy of the rules is kept on
            // purpose (clearAisleState says why), and so are the saved safety stops; only these three counts describe
            // the warehouse that was there.
            governingRules = 0;
            rulesBelowMinimum = 0;
            rulesAtMaximum = 0;
            branchTable.clear(); // the lines this table pinned belong to a warehouse that is gone
        } else {
            WarehouseRegistry.register(level, worldPosition, next);
            if (previous == null || !previous.dock().equals(next.dock()) || previous.facing() != next.facing()) {
                // Records, counts and request destinations refer to the rack positions of another layout. Kept records
                // of the same kind at the same aisle-local position would keep another inventory's counts, so every
                // member joins again and is read.
                clearAisleState();
                membership.invalidateAll();
            } else if (!previous.namesTheSameBlocks(next)) {
                // A branch moved its origin or turned round, so its positions name other blocks than they did. Nothing
                // may be carried over under its old label (ADR-033).
                remapState(previous, next);
            } else if (!previous.network().equals(next.network())) {
                // A branch that disappeared (a rail closed with a wrench or broken before the corner) keeps its origin
                // and its heading, so this is the arm a lost aisle lands in - no remap runs, and the removal pass that
                // follows is handed the NEW layout, whose labels for that branch name no block at all. Its keepers
                // must therefore be quietened here, while the layout that still names their blocks is in hand, or a
                // keeper left the warehouse with its lamp burning and its comparator running for ever (M21 review fix).
                quietenKeepersOutside(previous, next);
                membership.markAllDirty();
            }
        }
        setChanged();
    }

    /**
     * Every keeper this controller holds rules for whose rack position {@code next} no longer has stops signalling —
     * reached through {@code previous}, the layout that still names its block.
     * <p>
     * It deliberately does not remove the rules: {@link #refreshAllStockRules} and the membership pass drop them on the
     * evidence of a loaded block, which is the rule a maximum and a reserve depend on. This only takes the lamp and the
     * comparator value off a block nothing writes any more.
     */
    private void quietenKeepersOutside(WarehouseLayout previous, WarehouseLayout next) {
        for (RackPosition rack : List.copyOf(stockRules.keepers())) {
            if (!next.contains(rack))
                clearKeeperRuleState(previous, rack);
        }
    }

    /**
     * Moves everything this controller knows from the labels of {@code previous} to those of {@code next}, through the
     * <b>world positions</b> the labels stand for: {@code world = previous.rackPos(record)}, then the position
     * {@code next} gives that block, decided by the member standing there when a corner leaves a choice
     * ({@link #resolveRack}). A record whose block is no longer a rack position of this warehouse is dropped, exactly
     * as a member that left the aisle is dropped — and its items stay where they are, in the chest a player can still
     * open (ADR-033, {@code docs/warehouse-system.md} §4).
     * <p>
     * <b>No path here can lose an item.</b> Nothing is moved, taken or dropped: a remap only renames. The crane's
     * head is not touched at all, and its pose, its motion target and its job's locations are renamed through the same
     * world blocks as everything else ({@link #remapCrane}); a position that stopped existing reaches the crane as the
     * {@code MISSING} it already handles by aborting before the pick and rerouting after it. Filters and priorities live on the
     * blocks, stock rules are re-read from their keepers, request destinations are saved as world offsets and every
     * remapped storage location is snapshotted again, so every number is re-derived from the world within a few ticks.
     * <p>
     * What is deliberately <b>cancelled</b> rather than carried over is an open production order whose station no
     * longer exists: an order that kept its label would send a player's ingredients to a different machine, which is
     * the one failure this remap exists to prevent ({@code processMembership} only ever cancelled orders of a
     * <i>removed</i> record, and a renumber removes none).
     */
    private void remapState(WarehouseLayout previous, WarehouseLayout next) {
        List<LocationRecord> records = membership.records();
        List<RackPosition> misaligned = List.copyOf(membership.misalignedPositions());
        Map<RackPosition, Map<ItemKey, Long>> counts = new HashMap<>();
        for (LocationRecord record : records) {
            if (record.kind() == LocationKind.STORAGE)
                counts.put(record.position(), stock.countsAt(record.position()));
        }
        Map<RackPosition, List<KeeperRule>> rules = stockRules.saved();
        List<ProductionOrder<ItemKey, RackPosition>> orders = productionOrders.all();
        List<RetrievalRequest<ItemKey, BlockPos>> openRequests = requests.requests();
        // The Recipe Selector side's own memory (re-review fix, I5 and I7): holds waiting for an unloaded station and
        // what was last seen of each selector station follow their blocks like the orders do.
        Map<RackPosition, SelectorHold> selectorHolds = selectors.pendingHolds();
        Map<RackPosition, SelectorStations.LastSeen> selectorsSeen = selectors.lastSeen();
        Map<RackPosition, RackPosition> moved = new HashMap<>();
        Set<RackPosition> taken = new HashSet<>();
        for (RackPosition position : knownPositions(records, misaligned, rules, orders)) {
            Optional<RackPosition> to = resolveRack(next, previous.rackPos(position));
            // Two labels of the old warehouse can name one block (a rack beside a corner has a position on both of its
            // aisles), and only one of them may survive. The lowest in RackPosition.ORDER wins, and the loser is
            // dropped like any position that stopped existing; the next probe puts the block back where it belongs.
            if (to.isPresent() && next.contains(to.get()) && taken.add(to.get()))
                moved.put(position, to.get());
        }

        clearAisleState();
        List<LocationRecord> remappedRecords = new ArrayList<>(records.size());
        for (LocationRecord record : records) {
            RackPosition to = moved.get(record.position());
            if (to != null)
                remappedRecords.add(new LocationRecord(to, record.kind()));
        }
        List<RackPosition> remappedMisaligned = new ArrayList<>(misaligned.size());
        for (RackPosition position : misaligned) {
            RackPosition to = moved.get(position);
            if (to != null)
                remappedMisaligned.add(to);
        }
        membership.restore(remappedRecords, remappedMisaligned);
        for (LocationRecord record : membership.records(LocationKind.STORAGE)) {
            stock.restore(record.position(), Map.of());
            pendingSnapshots.addUrgent(record.position());
            // Until that snapshot runs, the planner must not read the missing filter entry as "accepts everything".
            filters.markUnread(record.position());
        }
        for (Map.Entry<RackPosition, Map<ItemKey, Long>> entry : counts.entrySet()) {
            RackPosition to = moved.get(entry.getKey());
            if (to != null && stock.contains(to))
                stock.restore(to, entry.getValue());
        }
        for (LocationRecord record : membership.records(LocationKind.OUTPUT))
            ports.markUnread(record.position());
        Map<RackPosition, List<KeeperRule>> remappedRules = new LinkedHashMap<>();
        List<RackPosition> droppedKeepers = new ArrayList<>();
        for (Map.Entry<RackPosition, List<KeeperRule>> entry : rules.entrySet()) {
            RackPosition to = moved.get(entry.getKey());
            if (to != null)
                remappedRules.put(to, entry.getValue());
            else
                droppedKeepers.add(entry.getKey());
        }
        stockRules.restore(remappedRules);
        // A keeper this warehouse no longer reads must stop signalling, or it leaves a lit lamp and a comparator value
        // for a rule nothing enforces any more (M15 review). Its world position comes from the layout that is being
        // taken away, which is why the old one is passed in.
        for (RackPosition dropped : droppedKeepers)
            clearKeeperRuleState(previous, dropped);
        stockRules.setCap(WareworksConfig.maxStockRules());
        requests.restore(openRequests); // destinations are world positions, so they never needed a label
        // Restored before they are cancelled, so an order whose machine is gone goes through the very path a removed
        // production station already uses: its plan ends with it, a crane fetching for it aborts or reroutes, and the
        // request waiting for it is given its promise back. It is then an ended order a player can see the reason of,
        // rather than one that silently vanished.
        List<ProductionOrder<ItemKey, RackPosition>> remappedOrders = new ArrayList<>(orders.size());
        Set<RackPosition> orphaned = new LinkedHashSet<>();
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            RackPosition to = moved.get(order.station());
            if (to == null) {
                remappedOrders.add(order);
                if (order.isOpen())
                    orphaned.add(order.station());
                continue;
            }
            ProductionOrder<ItemKey, RackPosition> remapped = order.atStation(to);
            // A Recipe Selector order's return input is a rack position too (ADR-085).
            RackPosition returnTo = order.selectorReturn().map(moved::get).orElse(null);
            remappedOrders.add(returnTo == null ? remapped : remapped.withSelectorReturn(returnTo));
        }
        productionOrders.restore(remappedOrders);
        Map<RackPosition, SelectorHold> remappedHolds = new LinkedHashMap<>();
        selectorHolds.forEach((rack, hold) -> {
            RackPosition to = moved.get(rack);
            if (to != null)
                remappedHolds.put(to, hold);
        });
        selectors.restorePendingHolds(remappedHolds);
        Map<RackPosition, SelectorStations.LastSeen> remappedSeen = new LinkedHashMap<>();
        selectorsSeen.forEach((rack, seen) -> {
            RackPosition to = moved.get(rack);
            if (to != null)
                remappedSeen.put(to, new SelectorStations.LastSeen(seen.returnRack().map(moved::get),
                        seen.selection(), seen.fluidReturnRack().map(moved::get), seen.selectionFluid()));
        });
        selectors.restoreLastSeen(remappedSeen);
        int cancelled = 0;
        for (RackPosition station : orphaned) {
            cancelled += productionOrders.ordersFor(station).size();
            cancelProductionOrdersAt(station);
        }
        productionRestorePending = true; // a truncated plan is checked on the first tick that knows the game time
        remapCrane(previous, next, moved);
        membership.markAllDirty();
        stockRulesRefreshPending = true;
        homePointsRefreshPending = true;
        Wareworks.LOGGER.info("The warehouse at {} was rebuilt: {} of {} locations kept their place, {} aisles"
                + (cancelled > 0 ? ", {} production orders cancelled with their station" : " ({} orders kept)"),
                worldPosition, remappedRecords.size(), records.size(), next.branchCount(),
                cancelled > 0 ? cancelled : remappedOrders.size());
    }

    /**
     * The crane goes through the same remap as everything else (M21 review fix, ADR-033): its pose, its motion target
     * and its job's two locations are moved from the old labels to the new ones through the world blocks they stood
     * for.
     * <p>
     * It used to be left out on the argument that "the branch at the dock is pinned to the dock, so a remap can never
     * move a position the crane is working on" — which holds for branch 0 and for nothing else. Branch indices are the
     * discovery order, and a rebuilt aisle can keep its index while it runs the other way or names another line of
     * blocks entirely; a crane that kept its number would be drawn on the wrong aisle from one tick to the next, drive
     * its route from a point it is not at, and deliver its items into whatever chest inherited its target's number.
     * <p>
     * A pose whose block is no longer on any aisle goes back onto the aisle at the dock
     * ({@link WarehouseLayout#parkedAtDock}), and a job location that was dropped keeps its old label and reaches the
     * crane as the missing location it already handles. <b>No item moves here.</b>
     */
    private void remapCrane(WarehouseLayout previous, WarehouseLayout next, Map<RackPosition, RackPosition> moved) {
        linkedDockEntity().ifPresent(dock -> dock.remapOnto(
                pose -> next.renamedFrom(previous, pose).orElseGet(() -> next.parkedAtDock(pose)),
                rack -> moved.getOrDefault(rack, rack)));
        // Every other crane of the warehouse goes through the same rename; one whose block is no aisle block any more
        // goes back onto its own dock (issue #14). Its dock's new site follows with the relink that comes next.
        for (CraneMember member : traffic.members()) {
            if (member.number() == 1)
                continue;
            craneOf(member).ifPresent(crane -> {
                Optional<int[]> site = next.aislePositionOf(member.dock(), Direction.Axis.X);
                crane.remapOnto(pose -> next.renamedFrom(previous, pose).orElseGet(() -> site
                        .map(at -> pose.handedOver(at[0], at[1]).withArm(CranePose.RETRACTED)
                                .withYaw(CranePose.yawOf(Headings.of(next.branch(at[0]).heading()))))
                        .orElse(pose)), rack -> moved.getOrDefault(rack, rack));
            });
        }
    }

    /** Every rack position this controller holds anything for, in {@link RackPosition#ORDER} and without duplicates. */
    private static List<RackPosition> knownPositions(List<LocationRecord> records, List<RackPosition> misaligned,
                                                     Map<RackPosition, List<KeeperRule>> rules,
                                                     List<ProductionOrder<ItemKey, RackPosition>> orders) {
        Set<RackPosition> positions = new TreeSet<>(RackPosition.ORDER);
        for (LocationRecord record : records)
            positions.add(record.position());
        positions.addAll(misaligned);
        positions.addAll(rules.keySet());
        for (ProductionOrder<ItemKey, RackPosition> order : orders)
            positions.add(order.station());
        return List.copyOf(positions);
    }

    /**
     * Forgets everything that belongs to the aisle. The reservations go with it: a crane that is no longer this
     * controller's keeps its items and job and continues without controller (it holds items it cannot deliver).
     * <p>
     * <b>The stock rules are deliberately kept</b> (M15 review fix). Everything else here is derived from inventories
     * that are read again within a few ticks, but a rule gates item movement in both irreversible directions: a
     * forgotten maximum stores items that are never moved back out, and a forgotten reserve is handed to automation and
     * cannot be recalled. Both ways back into the copy need the keeper's chunk to be loaded, so throwing it away here
     * would read "a keeper I cannot see" as "no rule" — exactly what saving the copy with the controller exists to
     * prevent. Instead {@link #refreshAllStockRules} re-probes every rack the copy holds on the next tick and drops the
     * ones that really are no keeper any more, on the evidence of a loaded block.
     */
    private void clearAisleState() {
        markChunkKeepDirty(); // M19: no members, so no requests and no orders either
        membership.clear();
        stock.clear();
        fluidStock.clear();
        pendingSnapshots.clear();
        filters.clear();
        ports.clear();
        collections.clear();
        pendingCollections.clear();
        stockRulesRefreshPending = true;
        homePointsRefreshPending = true;
        sharedInventories.clear();
        requests.clear();
        productionOrders.clear();
        selectors.clear();
        optimizerOrders.clear();
        fillRecipes.clear();
        dispatch.reset();
    }

    private ControllerStatus statusOf(@Nullable WarehouseLayout layout) {
        if (layout == null)
            return dockMisaligned ? ControllerStatus.DOCK_MISALIGNED
                    : dockInOtherWarehouse ? ControllerStatus.DOCK_IN_OTHER_WAREHOUSE : ControllerStatus.NO_DOCK;
        return layout.geometry().length() == 0 ? ControllerStatus.NO_RAILS : ControllerStatus.READY;
    }

    /** The linked dock (if loaded) loses this controller as its owner; another controller's link is left alone. */
    private void unlinkDock() {
        markChunkKeepDirty(); // M19: without a dock there is no crane job to hold chunks for
        // Every other crane leaves with the warehouse (issue #14): without the own dock there is no frame to drive in. A
        // crane still out on the rails holds where it stands until it is parked on its own dock, because the cranes it
        // shared the rails with are still on them and nobody gates them any more.
        for (CraneMember member : traffic.members()) {
            if (member.number() > 1)
                craneOf(member).ifPresent(StackerCraneBlockEntity::warehouseDissolved);
        }
        traffic.clear();
        leavingDocks = Set.of();
        docksLeftOut = 0;
        BlockPos dockPos = linkedDock;
        linkedDock = null;
        if (dockPos != null && level != null && level.isLoaded(dockPos)
                && level.getBlockEntity(dockPos) instanceof StackerCraneBlockEntity dock)
            // Which also puts its warehouse back to the one straight aisle its own rails describe: nobody names its
            // further aisles any more (ADR-033). A crane still out off that aisle keeps the network until it has
            // driven back to its dock (issue #76, ADR-100).
            dock.unlinkController(worldPosition);
    }

    private void processMembership(WarehouseLayout current) {
        MembershipChanges changes = membership.reconcile(current.network(), rack -> probe(current, rack));
        boolean changed = pruneRequests(current);
        // A production station or an input that comes or goes may change which stations select and which input
        // returns for one (ADR-085); the selector list is rebuilt from the stations on its next use.
        if (!changes.removed().isEmpty() || !changes.added().isEmpty())
            selectors.markStale();
        for (LocationRecord removed : changes.removed()) {
            if (removed.kind() == LocationKind.STORAGE)
                forgetStorageLocation(removed.position());
            else if (removed.kind() == LocationKind.OUTPUT) {
                // Through worldPosOf, not rackPos: a record whose aisle the warehouse no longer has stands for no
                // block at all, and reading it as one cancelled the open requests of whatever really stands at that
                // (x, y, side) on the first aisle - a working output station, losing a player's requests and the job
                // serving them (M21 review fix). The requests of the station that really left were cancelled two
                // lines above by pruneRequests, which asks the world rather than a label.
                current.worldPosOf(removed.position()).ifPresent(this::cancelRequestsFor);
                forgetPort(removed.position());
            }
            else if (removed.kind() == LocationKind.PRODUCTION)
                cancelProductionOrdersAt(removed.position()); // its orders can never finish
            else if (removed.kind() == LocationKind.KEEPER)
                // The keeper left the aisle (broken, replaced or turned away from it): its rules go with it, and if the
                // block is still there it stops calling for items — nothing enforces them any more.
                dropStockRulesAt(removed.position());
            else if (removed.kind() == LocationKind.HOME)
                // The home point left the warehouse (broken, replaced or turned away): the crane falls back to its
                // dock, and a second home point may become the first. Both are decided by the refresh, which also
                // switches the lamps of the blocks that are still standing (M21, ADR-034).
                homePointsRefreshPending = true;
            else if (removed.kind() == LocationKind.OPTIMIZER)
                // The optimizer left the warehouse (broken, replaced or turned away): its order goes with it, so no
                // further trip is planned for a list nobody can see. A trip under way is finished all the same, because
                // a crane never gives a job back (issue #46, ADR-079).
                optimizerOrders.remove(removed.position());
            changed = true;
        }
        for (LocationRecord added : changes.added()) {
            changed = true;
            if (added.kind() == LocationKind.KEEPER) {
                // Read at once, not on a later tick: a keeper a player just placed governs from now on, and a plan in
                // this very tick must not store past the maximum it carries.
                readStockRulesAt(added.position());
                continue;
            }
            if (added.kind() == LocationKind.HOME) {
                // Judged on this same tick (the refresh runs right after this pass), so a home point a player just
                // placed either lights up or says why it does not, instead of looking dead until the next cadence.
                homePointsRefreshPending = true;
                continue;
            }
            if (added.kind() == LocationKind.OUTPUT) {
                // Resolved by the next port pass (the port's own onLoad usually beats it to it): until then it keeps the
                // default policy, which is the harmless answer in both directions (AislePorts).
                ports.markUnread(added.position());
                continue;
            }
            if (added.kind() == LocationKind.PRODUCTION) {
                // A station that joins gets its lamp decided at once (M20 review fix): a block state survives every save
                // and a /setblock, so a station arriving with a lit lamp and nothing behind it would keep it until the
                // next stop of one of its own products, and the sweep flag may already be set for the stations before it.
                lightOrClearProductionStop(current.rackPos(added.position()));
                continue;
            }
            if (added.kind() != LocationKind.STORAGE)
                continue;
            // A new storage location is indexed empty at once and read within the next ticks (this tick first, at most
            // maxSnapshotsPerTick per tick); if its inventory is not loaded, the round robin reads it later.
            if (!stock.contains(added.position()))
                stock.restore(added.position(), Map.of());
            pendingSnapshots.addUrgent(added.position());
            // Until that snapshot runs, the planner must not read the missing filter entry as "accepts everything".
            filters.markUnread(added.position());
        }
        if (changed) {
            setChanged();
            // The member that joined or left may be a package door, and the hook that marked this pass may have run
            // before a screen's push read the old records (M27, ADR-065 D9).
            doors.markDirty();
        }
    }

    private void forgetStorageLocation(RackPosition rack) {
        pendingSnapshots.remove(rack);
        filters.remove(rack);
        dispatch.forgetRefusals(rack);
        sharedInventories.remove(rack).ifPresent(promoted -> handOver(rack, promoted));
        stock.remove(rack);
        // A fluid bay's contents never move to another location: there is no shared-tank case to hand over, because a
        // bay is its own tank (D3). A broken bay loses its fluid and says so; the index simply forgets it.
        fluidStock.remove(rack);
    }

    /**
     * Classifies one rack position, in three ways rather than two (ADR-033): the member there is this position's if it
     * is aligned with it; it is <b>another position's</b> — {@link RackProbe#EMPTY} here — if it is aligned with one of
     * the other branches of this same warehouse that also reach the block, which is what happens at a corner; and only
     * a member aligned with none of them is {@link RackProbe#MISALIGNED}. Without the middle case a perfectly built
     * corner rack would be reported misaligned at its non-owning position and could register twice. A warehouse that
     * never bends has exactly one candidate per block, so the middle case never fires there.
     * <p>
     * <b>The order of the three questions is the rule, not a detail.</b> Nothing is written before ownership is
     * decided, and only the lowest candidate of a block may write at all. Aligning first and asking afterwards made
     * the probe destroy the very premise the ownership rule rests on — that each candidate of a block requires its own
     * facing — because {@code alignToAisle} is exactly what changes that facing (M21 review fix).
     */
    private RackProbe probe(WarehouseLayout current, RackPosition rack) {
        BlockPos pos = current.rackPos(rack);
        if (!current.isRackPosition(pos))
            // The column this label names is an aisle block of another branch of this same warehouse - the rail just
            // before a corner, and everything above it, which is where the crane's mast travels. A full scan walks
            // every rack position of the network, so it reaches those few labels even though no player can ever be
            // offered them any more; and the label of a branch that is gone lands on the dock block, whose whole
            // sentinel argument is that every question about it gets the harmless answer (M21 review fix).
            return RackProbe.EMPTY;
        if (!level.isLoaded(pos))
            return RackProbe.UNLOADED;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof WarehouseMember member) || blockEntity.isRemoved())
            return RackProbe.EMPTY;
        if (member.locationKind() == LocationKind.STORAGE && !(member instanceof StorageMember))
            return RackProbe.EMPTY; // a storage kind the controller cannot read
        BranchLayout branch = current.branch(rack.branch());
        if (member.isAlignedWith(branch, rack.side()))
            return RackProbe.member(member.locationKind()); // already this position's: nothing is written
        // Ownership is decided before anything is written. A block beside a corner is a rack position of two aisles
        // at once and each of them wants its own facing there, so aligning first and asking afterwards let both of
        // them write: the same terminal registered as an output on both aisles and its block state flipped twice
        // every tick for ever - the M10 failure mode, reproduced inside a single warehouse (M21 review fix).
        if (belongsToAnotherBranch(current, member, pos, rack))
            return RackProbe.EMPTY;
        if (!adaptsMembersAt(current, pos, rack))
            // Another candidate of this same block is the one that may turn it - and the one that reports it. A
            // block beside a corner that fits neither aisle is ONE badly turned block, so only its lowest candidate
            // may call it misaligned: reporting it here as well stored two rack positions for it and made the
            // goggles read "Misaligned blocks: 2" for a single interface (M21 review fix).
            return RackProbe.EMPTY;
        // A member whose block state depends on where the aisle is (the terminal's intake port) adapts it here, so
        // this probe already classifies the corrected state. It writes only on a real change, and only when this
        // controller owns the member's block state, so two aisles sharing a rack plane cannot fight over it
        // (WarehouseMember §doc, WarehouseRegistry#ownsMemberState, M10 review fix).
        member.alignToAisle(worldPosition, branch, rack.side());
        return member.isAlignedWith(branch, rack.side()) ? RackProbe.member(member.locationKind())
                : RackProbe.MISALIGNED;
    }

    /**
     * Whether {@code rack} is the one candidate of the block at {@code pos} that may turn a member towards its aisle:
     * the <b>lowest</b> of them, which is the first this warehouse names for that block and therefore the same one on
     * every pass. A member that fits no aisle of a corner is then adapted once by one aisle, instead of being pulled
     * back and forth between two of them, and is <b>counted once</b>: the other candidates answer
     * {@link RackProbe#EMPTY}, so one badly turned block is one entry in the misaligned set. A warehouse that never
     * bends has exactly one candidate per block, so this is always true there and the probe does literally what it did
     * before M21.
     */
    private static boolean adaptsMembersAt(WarehouseLayout current, BlockPos pos, RackPosition rack) {
        List<RackPosition> candidates = current.candidates(pos);
        return candidates.isEmpty() || candidates.getFirst().equals(rack);
    }

    /** Whether {@code member} is aligned with another branch of this warehouse that also reaches {@code pos}. */
    private boolean belongsToAnotherBranch(WarehouseLayout warehouse, WarehouseMember member, BlockPos pos,
                                           RackPosition rack) {
        if (warehouse.branchCount() <= 1)
            return false;
        for (RackPosition candidate : warehouse.candidates(pos)) {
            if (!candidate.equals(rack)
                    && member.isAlignedWith(warehouse.branch(candidate.branch()), candidate.side()))
                return true;
        }
        return false;
    }

    /**
     * The rack position the block at {@code pos} occupies in {@code warehouse}, decided the way the ownership rule
     * decides it (ADR-033): a block beside a corner is laterally beside a straight rail of two aisles at once, and the
     * member standing there picks which one it belongs to by the way it faces.
     * <p>
     * A warehouse that never bends offers at most one candidate per block, so this is literally what
     * {@code BranchLayout#worldToLocal} answered before M21. Where there is a choice and nothing decides it — the
     * block is empty and this controller knows nothing about either position — the lowest branch wins, which keeps the
     * answer deterministic; the next probe of a member that really stands there corrects it.
     */
    private Optional<RackPosition> resolveRack(WarehouseLayout warehouse, BlockPos pos) {
        List<RackPosition> candidates = warehouse.candidates(pos);
        if (candidates.size() <= 1)
            return candidates.isEmpty() ? Optional.empty() : Optional.of(candidates.getFirst());
        if (level != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof WarehouseMember member
                && !((BlockEntity) member).isRemoved()) {
            for (RackPosition candidate : candidates) {
                if (member.isAlignedWith(warehouse.branch(candidate.branch()), candidate.side()))
                    return Optional.of(candidate);
            }
        }
        for (RackPosition candidate : candidates) {
            if (membership.kindAt(candidate).isPresent() || membership.isMisaligned(candidate))
                return Optional.of(candidate);
        }
        return Optional.of(candidates.getFirst());
    }

    /** {@link #resolveRack} against the warehouse as it is now; empty without a dock. */
    Optional<RackPosition> rackAt(BlockPos pos) {
        return layout == null ? Optional.empty() : resolveRack(layout, pos);
    }

    private void onAisleLetterChanged(int index) {
        if (level == null || level.isClientSide)
            return;
        char letter = AisleLetterBehaviour.letterOf(index);
        char before = carriedAisleLetter;
        carriedAisleLetter = letter;
        // The name follows the letter it was given to (M25, issue #15), and it does so BEFORE the layout is looked at
        // (M25 review fix). The names deliberately outlive a dock that was lost, moved or turned, and the value box
        // deliberately still scrolls then - so "no layout" is a state in which a letter really does move and a name
        // really has to move with it. Returning early left the name on the old letter, and because the rename is a
        // swap, scrolling back then moved it onto the letter the warehouse had just taken: a state no further scroll
        // could repair.
        //
        // The old letter comes from this controller's own field rather than from the layout, for the same reason:
        // without a layout there is no letter to read there. ScrollValueBehaviour#setValue has already written its
        // own field by the time it calls this back, which is why the previous value cannot be read off the box.
        //
        // It is a SWAP, not an overwrite, because scrolling the box is reversible and the table's answer to it has to
        // be too: scrolling back restores exactly what was there. It also mirrors what the next re-link does to the
        // letters themselves - BranchTable#assign gives branch 0 this box's letter and moves the branch that held it
        // to the lowest free one - so each name stays with the aisle the player gave it to.
        if (before != letter && !names.isEmpty()) {
            names.rename(before, letter);
            // setChanged() and sendData() once, so the moved name is saved and drawn. applyLayout does both for a
            // warehouse that has one; without a layout nothing else would.
            nameChanged();
        }
        if (layout != null)
            applyLayout(layout.withLetter(letter));
    }

    // --- lifecycle -----------------------------------------------------------------------------------------------

    /** Registers the saved layout at once (also in chunks that do not tick) and re-links on the first tick. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (!(level instanceof ServerLevel))
            return;
        if (layout != null)
            WarehouseRegistry.register(level, worldPosition, layout);
        relinkRequested = true;
        // Flag only, never a ticket: this runs inside Level#tickBlockEntities' fresh-block-entity pass, and forcing a
        // chunk loads block entities, which would re-enter this method (M19, ADR-031).
        markChunkKeepDirty();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        Direction before = facing();
        super.setBlockState(state);
        if (facing() != before)
            relinkRequested = true; // rotated: another dock position
    }

    /**
     * Real removal: the dock loses its controller link, the keepers stop signalling for a warehouse that no longer
     * exists, and the aisle leaves the registry. A chunk unload does none of this ({@link #invalidate()}, ADR-013).
     */
    @Override
    public void remove() {
        super.remove();
        if (level instanceof ServerLevel) {
            unlinkDock();
            clearAllKeeperRuleStates(layout);
            clearAllHomePointStates();
            clearAllProductionStops();
            WarehouseRegistry.unregister(level, worldPosition);
            // The owner of the tickets is gone, so the tickets go with it, in this tick. A ticket that outlives its
            // owner is the one defect this whole feature must not have (M19, ADR-031).
            AisleChunkTickets.releaseOnRemove(level, worldPosition);
        }
    }

    /**
     * Removal or chunk unload. The level is not touched here (it may be unloading); a dock that stays loaded notices a
     * lost controller in its own periodic check ({@code StackerCraneBlockEntity#validateControllerLink}).
     */
    @Override
    public void invalidate() {
        super.invalidate();
        if (level instanceof ServerLevel) {
            WarehouseRegistry.unregister(level, worldPosition);
            // A safety net: our own ticket keeps this chunk loaded, so a runtime unload while holding is pathological.
            // During a shutdown this must NOT release, or the save would lose the hold and with it an in-progress job.
            AisleChunkTickets.releaseOnInvalidate(level, worldPosition);
        }
    }

    // --- goggles -------------------------------------------------------------------------------------------------

    /**
     * How many aisles the goggle line names before it falls back to "and N more" (M21, ADR-033). A goggle tooltip is
     * read at a glance and the address format allows 26 aisles; six letters and six numbers is about as much as one
     * line carries, and {@code /wareworks chunks} and the controller's display board are where the rest belongs.
     */
    private static final int GOGGLE_AISLES_LISTED = 6;

    /**
     * One {@code "letter length"} entry per aisle, in aisle order, for {@link WareworksLang#networkAisles} — and
     * {@code "letter name"} for an aisle a player has named (M25, issue #15, ADR-038).
     * <p>
     * The name <b>replaces</b> the length rather than being added to it. The warehouse's total rails are already on
     * the line above ({@link WareworksLang#networkSize}), the line's own budget is six entries ("six letters and six
     * numbers is about as much as one line carries"), and a length is what a player stops caring about once the aisle
     * has a name: "Aisles: A Ores, B Metals, C 14" is one line a player reads at a glance, while
     * "A Ores 16, B Metals 14, C 14" is not.
     * <p>
     * Public so that the tests which assert this line build it from the one implementation instead of a copy of it:
     * a second copy of the rule is a second rule ({@code CombVisualScenario}).
     */
    public static List<String> aisleEntries(NetworkGoggleInfo network) {
        List<String> entries = new ArrayList<>(network.aisleCount());
        for (int aisle = 0; aisle < network.aisleCount(); aisle++) {
            String letter = network.letterOf(aisle).map(String::valueOf).orElse("?");
            String length = String.valueOf(network.aisleLengths().get(aisle));
            entries.add(letter + " " + network.nameOf(aisle).orElse(length));
        }
        return entries;
    }

    /** A player looks at the controller through goggles (server): refresh the summary and sync a change (throttled). */
    @Override
    public void onGoggleObserved() {
        if (level == null || level.isClientSide || isVirtual() || isRemoved())
            return;
        ControllerGoggleSummary next = createSummary();
        if (!next.equals(summary)) {
            summary = next;
            summarySync.markPending();
        }
        if (summarySync.tryConsume(level.getGameTime()))
            sendData(); // otherwise throttled: a later observation sends it
    }

    private ControllerGoggleSummary createSummary() {
        int length = layout == null ? 0 : layout.geometry().length();
        int height = layout == null ? 0 : layout.geometry().height();
        return new ControllerGoggleSummary(status, length, height, membership.storageCount(), filteredLocationCount(),
                prioritisedLocationCount(), membership.inputCount(), membership.outputCount(), acceptingPortCount(),
                collectingPortCount(), membership.productionCount(),
                membership.misalignedCount(), stock.distinctKeys(), stock.totalItems(),
                // The fluid numbers come from the parallel index and are 0 for every warehouse without a fluid bay,
                // which keeps that warehouse's tooltip and its chunk packet exactly what they were (M30, D10).
                fluidStock.distinctKeys(), fluidStock.totalItems(), requests.openCount(),
                productionOrders.openCount(), governingRules, rulesBelowMinimum, rulesAtMaximum, stockPauses.size(),
                chunkKeepReason, chunkKeepChunks, aisleName(aisleLetter()), networkInfo(),
                // A fresh throughput snapshot on top of the dock's cached record (M25, issue #16, ADR-039). The dock
                // keeps its published goggle data free of the measurement on purpose — it publishes several times a
                // second while the crane works, and a line that came and went that often would flicker for ever — so
                // the number has to be merged in where it is really wanted. Here that is safe and exact, because this
                // method runs in exactly two places, neither of them a tick: an observation (throttled to one packet a
                // second) and a naming click.
                linkedDockEntity().map(dock -> dock.goggleInfo().withThroughput(dock.throughput())),
                dispatch.lastReason(), ControllerGoggleSummary.tankWaitOf(dispatch.lastReasons(), dispatch.lastReason()),
                craneRoster());
    }

    /**
     * Server: the cranes of a warehouse with several, as the controller's goggles list them (issue #14, ADR-075 §15.1),
     * with how long each job still takes; empty for a warehouse of one crane. One block entity lookup per crane, asked
     * while somebody looks at the controller.
     */
    public Optional<CraneRoster> craneRoster() {
        if (craneCount() < 2)
            return Optional.empty();
        int refused = linkedDockEntity().flatMap(StackerCraneBlockEntity::discoveredNetwork)
                .map(RailNetwork::refusedDocks).orElse(0) + docksLeftOut;
        return Optional.of(CraneRoster.of(CraneRosters.entries(this, true), refused,
                WareworksConfig.maxCranesPerNetwork()));
    }

    /**
     * Server: how many cranes this warehouse has and how many of them work, wait and are paused (issue #14, ADR-075
     * §15.2), for the terminal's crane line. {@link CraneCounts#NONE} without a warehouse; one crane for every
     * warehouse built up to 0.17.1. One block entity lookup per crane and no route question.
     */
    public CraneCounts craneCounts() {
        if (layout == null)
            return CraneCounts.NONE;
        return CraneRoster.of(CraneRosters.entries(this, false), 0, 0).counts();
    }

    /**
     * Server: what the goggles and the aisle display board should say about the shape of the rails (M21, issue #1,
     * ADR-033), or nothing at all for a warehouse of one aisle whose rails simply end — which is every warehouse built
     * before M21.
     * <p>
     * The shape is the <b>dock's</b> discovery, not the controller's own layout: the dock is what walks the rails, and
     * it is the only place that knows where the walk stopped and why. Without a loaded dock there is nothing to say,
     * and the status line already says that much.
     * <p>
     * Computed on demand from state both blocks already hold, so it is a handful of field reads and never a scan
     * (ADR-026). The goggle tooltip reads the synced copy inside {@link ControllerGoggleSummary} instead, because it
     * runs on the client.
     */
    public Optional<NetworkGoggleInfo> networkInfo() {
        WarehouseLayout shown = layout;
        if (shown == null)
            return Optional.empty();
        return linkedDockEntity().flatMap(StackerCraneBlockEntity::discoveredNetwork)
                .flatMap(network -> NetworkGoggleInfo.of(network, shown.branchLetters(), names));
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        ControllerGoggleSummary shown = summary;
        WareworksLang.translate(WareworksLang.GOGGLES_WAREHOUSE_CONTROLLER).forGoggles(tooltip);
        // "Warehouse A", and "Warehouse A — Ores" once the aisle at the dock has a name (M25, issue #15, ADR-038).
        // The name travels in the synced summary, never read off the server's table, because this runs on the client.
        WareworksLang.warehouseLetter(aisleLetter(), shown.aisleName()).forGoggles(tooltip, 1);
        switch (shown.status()) {
            case READY -> WareworksLang.translate(WareworksLang.GOGGLES_STATUS_READY).style(ChatFormatting.GREEN)
                    .forGoggles(tooltip, 1);
            case NO_RAILS -> WareworksLang.translate(WareworksLang.GOGGLES_STATUS_NO_RAILS).style(ChatFormatting.GOLD)
                    .forGoggles(tooltip, 1);
            case NO_DOCK -> WareworksLang.translate(WareworksLang.GOGGLES_STATUS_NO_DOCK).style(ChatFormatting.GOLD)
                    .forGoggles(tooltip, 1);
            case DOCK_MISALIGNED -> WareworksLang.translate(WareworksLang.GOGGLES_STATUS_DOCK_MISALIGNED)
                    .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
            case DOCK_IN_OTHER_WAREHOUSE -> WareworksLang.translate(WareworksLang.GOGGLES_STATUS_DOCK_IN_OTHER_WAREHOUSE)
                    .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
        }
        // Without an aisle there is nothing to count: every line below would read 0.
        if (!shown.status().hasAisle())
            return true;
        // The size of the warehouse. One aisle reads exactly as it always did; a warehouse that bends says how many
        // rails and aisles it is made of instead, and lists them underneath (M21, issue #1, ADR-033).
        Optional<NetworkGoggleInfo> network = shown.network();
        if (network.isPresent() && network.get().aisleCount() > 1) {
            NetworkGoggleInfo info = network.get();
            WareworksLang.networkSize(info.rails(), info.aisleCount(), shown.mastHeight()).forGoggles(tooltip, 1);
            WareworksLang.networkAisles(aisleEntries(info), GOGGLE_AISLES_LISTED).forGoggles(tooltip, 2);
        } else {
            WareworksLang.aisleSize(shown.aisleLength(), shown.mastHeight()).forGoggles(tooltip, 1);
        }
        // Where the rails were cut off short of what a player laid, and by what. Never merged into one message with
        // the status above: a warehouse can be perfectly ready and still stop at a rail that branches.
        network.filter(NetworkGoggleInfo::stopsShort)
                .ifPresent(info -> WareworksLang.networkStop(dockPos().offset(info.stopDx(), 0, info.stopDz()),
                        info.stop()).style(ChatFormatting.GOLD).forGoggles(tooltip, 1));
        WareworksLang.countLine(WareworksLang.GOGGLES_STORAGE_LOCATIONS, shown.storageLocations())
                .forGoggles(tooltip, 1);
        if (shown.filteredLocations() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_FILTERED_LOCATIONS, shown.filteredLocations())
                    .forGoggles(tooltip, 2);
        // A count, so the summary stays bounded whatever the warehouse holds, and only while something is prioritised.
        if (shown.prioritisedLocations() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_PRIORITISED_LOCATIONS, shown.prioritisedLocations())
                    .forGoggles(tooltip, 2);
        WareworksLang.stationCounts(shown.inputs(), shown.outputs()).forGoggles(tooltip, 1);
        // Indented under the station counts, and only while a port really accepts: an aisle of plain outputs shows the
        // line it always showed (M17, issue #12).
        if (shown.acceptingPorts() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_ACCEPTING_PORTS, shown.acceptingPorts())
                    .forGoggles(tooltip, 2);
        // And the collecting ones, by the same rule (M18, issue #13): the third direction is the other answer to "why is
        // nothing arriving at my input" — because the warehouse fetches instead.
        if (shown.collectingPorts() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_COLLECTING_PORTS, shown.collectingPorts())
                    .forGoggles(tooltip, 2);
        if (shown.productionStations() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_PRODUCTION_STATIONS, shown.productionStations())
                    .forGoggles(tooltip, 1);
        if (shown.misaligned() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_MISALIGNED_COUNT, shown.misaligned())
                    .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
        WareworksLang.countLine(WareworksLang.GOGGLES_ITEM_TYPES, shown.itemTypes()).forGoggles(tooltip, 1);
        WareworksLang.countLine(WareworksLang.GOGGLES_ITEMS_STORED, shown.totalItems()).forGoggles(tooltip, 1);
        // What the warehouse holds as FLUID, directly under the two item numbers and never merged into them (M30,
        // issue #21, D10): the item lines come from the item index, and a warehouse holding "lava: 64 buckets" and
        // "bucket: 17" has to say both without either pretending to be the other.
        //
        // Behind one guard, so a warehouse without a fluid bay — which is every warehouse built before M30 — shows the
        // tooltip it always showed, down to the byte: the two synced fields are left out of the tag under the same
        // condition. This tooltip is already 14 lines for an ordinary working warehouse, so two more lines are paid for
        // by the one build that wanted them.
        //
        // Shown in BUCKETS although everything inside is counted in millibuckets (D9), with the bay's own two rules:
        // two fraction digits, and millibuckets instead for a total a bucket figure would round to 0 — a warehouse
        // holding 7 mB must not say it holds nothing.
        if (shown.fluidTypes() > 0) {
            WareworksLang.countLine(WareworksLang.GOGGLES_FLUID_TYPES, shown.fluidTypes()).forGoggles(tooltip, 1);
            WareworksLang.fluidStored(shown.fluidMillibuckets()).forGoggles(tooltip, 1);
        }
        WareworksLang.countLine(WareworksLang.GOGGLES_OPEN_REQUESTS, shown.openRequests()).forGoggles(tooltip, 1);
        if (shown.productionOrders() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_PRODUCTION_ORDERS, shown.productionOrders())
                    .forGoggles(tooltip, 1);
        // What the aisle's stock keepers are doing to it (M15, issue #3). The two warnings are indented under the
        // count and are left out while they are 0, so an aisle whose rules are all satisfied shows one quiet line.
        if (shown.stockRules() > 0) {
            WareworksLang.countLine(WareworksLang.GOGGLES_STOCK_RULES, shown.stockRules()).forGoggles(tooltip, 1);
            if (shown.rulesBelowMinimum() > 0)
                WareworksLang.countLine(WareworksLang.GOGGLES_RULES_BELOW_MINIMUM, shown.rulesBelowMinimum())
                        .style(ChatFormatting.GOLD).forGoggles(tooltip, 2);
            if (shown.rulesAtMaximum() > 0)
                WareworksLang.countLine(WareworksLang.GOGGLES_RULES_AT_MAXIMUM, shown.rulesAtMaximum())
                        .style(ChatFormatting.GOLD).forGoggles(tooltip, 2);
        }
        // The safety stop is red, not gold: it is the one line that means a machine ate a batch and the warehouse
        // stopped making that item until a player looks at it (M15 part 2, issue #3).
        //
        // It is deliberately outside the stock-rule block (M20 review fix). Since M20 any order's lost batch arms the
        // stop, and the item it holds is normally an intermediate of a chain that no rule governs at all - an aisle
        // without a single stock keeper can be holding one. Nested under the rules while there are any, on its own line
        // when there are none.
        //
        // It says "Stopped products", the very line the production station and the aisle's display board show for the
        // same number (M20 part 2): a player meets this count on three surfaces and has to recognize it as one state.
        if (shown.rulesPaused() > 0)
            WareworksLang.countLine(WareworksLang.GOGGLES_PRODUCTION_STOPPED, shown.rulesPaused())
                    .style(ChatFormatting.RED).forGoggles(tooltip, shown.stockRules() > 0 ? 2 : 1);
        // What this aisle is doing with chunks (M19, issue #10). Left out entirely while there is nothing to report,
        // which is every aisle on a server that has chunk loading switched off - the default.
        if (shown.chunkKeepReason() != ChunkKeepReason.NONE)
            chunkKeepLine(shown).forGoggles(tooltip, 1);
        // A warehouse with several cranes lists them instead of the one crane at its own dock (issue #14, ADR-075):
        // one crane's status, job and minute would be a third of the story told as if it were all of it.
        Optional<CraneRoster> roster = shown.cranes();
        roster.ifPresent(cranes -> addRosterLines(tooltip, cranes, shown));
        shown.crane().filter(crane -> roster.isEmpty()).ifPresent(crane -> {
            WareworksLang.translate(WareworksLang.GOGGLES_STACKER_CRANE).style(ChatFormatting.GRAY).forGoggles(tooltip, 1);
            // The short form, which is what the throughput adds here: the busy headline and, above zero, the blocked
            // share — the two numbers a player came to this block for ("is the crane my bottleneck, and is anything
            // holding it"). The breakdown and the trip counts stay on the dock (M25, issue #16, ADR-039). This
            // tooltip is already 14 lines for an ordinary working warehouse and about 28 for a built-out one, so two
            // is what it can afford, and not showing the held items keeps it to two.
            crane.addGoggleLines(tooltip, 2, false);
        });
        // A fluid line's planned wait gets its own line when the request waiting for its product answers first
        // (issue #70): "Last planning: no crane with a fluid tank can serve this fluid line".
        for (LangBuilder line : planLines(shown))
            line.forGoggles(tooltip, 1);
        // What a player has to do to see a name here at all (M25, issue #15, ADR-038). It is the last line of the
        // tooltip and dark grey, so it never pushes a number anybody asked for out of the way.
        if (showsNamingHint(shown))
            WareworksLang.translate(WareworksLang.GOGGLES_AISLE_NAME_HINT).style(ChatFormatting.DARK_GRAY)
                    .forGoggles(tooltip, 1);
        return true;
    }

    /**
     * The goggles' planning lines of {@code shown}, one per {@link ControllerGoggleSummary#planReasons()}. Public and
     * static so a GameTest can check on a server what the client draws.
     */
    public static List<LangBuilder> planLines(ControllerGoggleSummary shown) {
        return shown.planReasons().stream().map(WareworksLang::lastPlan).toList();
    }

    /**
     * The crane list of a warehouse with several cranes (client, goggles, issue #14): "Cranes: 3 (2 working, 1
     * waiting)", one line per listed crane, "...and N more" for the rest, and — while the maximum kept docks out and
     * the stop line above does not already say so — how many.
     */
    private static void addRosterLines(List<Component> tooltip, CraneRoster roster, ControllerGoggleSummary shown) {
        CraneTrafficLang.cranesHead(roster.counts()).forGoggles(tooltip, 1);
        for (CraneRoster.Entry entry : roster.entries())
            rosterLine(entry, shown).forGoggles(tooltip, 2);
        if (roster.unlisted() > 0)
            WareworksLang.translate(WareworksLang.GOGGLES_MORE_ENTRIES, WareworksLang.number(roster.unlisted()))
                    .style(ChatFormatting.DARK_GRAY).forGoggles(tooltip, 2);
        boolean stopSaysIt = shown.network().map(NetworkGoggleInfo::stop).orElse(NetworkStop.END)
                == NetworkStop.MAX_CRANES;
        if (roster.refusedDocks() > 0 && !stopSaysIt)
            WareworksLang.translate(CraneTrafficLang.GOGGLES_CRANES_REFUSED,
                    WareworksLang.number(roster.refusedDocks()), WareworksLang.number(roster.maxCranes()))
                    .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
    }

    /** One crane's line: "1: Storing to A-03-07R, about 12 s", "2: waiting for crane 1", "3: idle". */
    private static LangBuilder rosterLine(CraneRoster.Entry entry,
            ControllerGoggleSummary shown) {
        LangBuilder number = WareworksLang.number(entry.number()).style(ChatFormatting.GOLD);
        if (entry.activity().isJob() && entry.target().isPresent()) {
            String target = shown.crane().map(crane -> crane.address(entry.target().get()))
                    .orElseGet(() -> CraneGoggleInfo.NONE.address(entry.target().get()));
            LangBuilder activity = WareworksLang.translate(displayKeyOf(entry.activity()))
                    .style(ChatFormatting.WHITE);
            LangBuilder where = WareworksLang.text(target).style(ChatFormatting.GOLD);
            if (entry.hasSeconds())
                return WareworksLang.translate(CraneTrafficLang.GOGGLES_ROSTER_JOB, number, activity, where,
                        WareworksLang.number(entry.seconds()).style(ChatFormatting.GOLD)).style(ChatFormatting.GRAY);
            return WareworksLang.translate(CraneTrafficLang.GOGGLES_ROSTER_JOB_NO_TIME, number, activity, where)
                    .style(ChatFormatting.GRAY);
        }
        ChatFormatting colour = switch (entry.activity()) {
            case WAITING, PAUSED, UNLOADED -> ChatFormatting.GOLD;
            case STRANDED -> ChatFormatting.RED;
            default -> ChatFormatting.GRAY;
        };
        return WareworksLang.translate(CraneTrafficLang.rosterKey(entry.activity()), number,
                WareworksLang.number(entry.otherCrane()).style(ChatFormatting.WHITE)).style(colour);
    }

    /** The word "Crane Status" uses for a job, which the controller's crane list reuses. */
    private static String displayKeyOf(CraneRoster.Activity activity) {
        return switch (activity) {
            case STORING -> WareworksLang.DISPLAY_CRANE_STORING;
            case RETRIEVING -> WareworksLang.DISPLAY_CRANE_RETRIEVING;
            case SUPPLYING -> WareworksLang.DISPLAY_CRANE_SUPPLYING;
            case COLLECTING -> WareworksLang.DISPLAY_CRANE_COLLECTING;
            case HANDING_OVER -> WareworksLang.DISPLAY_CRANE_HANDING_OVER;
            case FILLING -> WareworksLang.DISPLAY_CRANE_FILLING;
            case POURING -> WareworksLang.DISPLAY_CRANE_POURING;
            case RELOCATING -> WareworksLang.DISPLAY_CRANE_RELOCATING;
            case IDLE, WAITING, MOVING_ASIDE, UNLOADED, STRANDED -> WareworksLang.DISPLAY_CRANE_IDLE;
            case PAUSED -> WareworksLang.DISPLAY_CRANE_PAUSED;
        };
    }

    /**
     * Whether the controller's goggles teach the naming gesture (M25, issue #15, ADR-038): only while <b>no name is
     * visible on them at all</b>, so it teaches until this tooltip can show a name of its own.
     * <p>
     * The gate is deliberately "nothing on this tooltip carries a name" and not "the warehouse has no name anywhere".
     * The two synced carriers are the whole truth a client has; a stale name left on a letter this warehouse has no
     * aisle for any more would be invisible either way, so hiding the hint for it would hide it for nothing; and the
     * alternative is a third synced value that exists only to suppress a hint.
     * <p>
     * <b>Where the two readings really differ, said plainly</b> (M25 review fix), because the words elsewhere used to
     * promise more than this: {@link ControllerGoggleSummary#aisleName()} is the <b>dock</b> aisle's name only, and
     * {@link NetworkGoggleInfo#names} lists {@value NetworkGoggleInfo#NAMES_LISTED} aisles. So on a warehouse of more
     * than six aisles whose only named aisle is the seventh or later, this keeps returning {@code true} while the
     * name is saved, drawn on that aisle's members' address lines and drawn on the display board's names row. A hint
     * that outstays its welcome, not a wrong number — and the price of exactness is a 26th component on a record
     * whose own javadoc warns that an added argument silently shifts every count after it.
     * <p>
     * Its own method so that the rule has exactly one implementation: the tooltip draws it and
     * {@code gametest.WarehouseControllerGameTests#aisleNameSurfaces} asserts it, on a dedicated server where a goggle
     * line cannot be built at all ({@code LangBuilder#forGoggles} measures the client font).
     */
    public static boolean showsNamingHint(ControllerGoggleSummary shown) {
        return shown.aisleName().isEmpty() && shown.network().filter(NetworkGoggleInfo::hasNames).isEmpty();
    }

    /**
     * The goggle line for the chunk hold: what is held and why, or what stops the aisle from holding. The two refusals
     * that are about a number name both numbers, because "needs 12 of 8 chunks" is the only form a player can act on.
     */
    private static LangBuilder chunkKeepLine(ControllerGoggleSummary shown) {
        ChunkKeepReason reason = shown.chunkKeepReason();
        if (reason.isHolding())
            return WareworksLang.chunkLoading(shown.chunkKeepChunks(), reason);
        return switch (reason) {
            case AT_LEVEL_LIMIT -> WareworksLang.chunkLoadingAtLimit(WareworksConfig.maxTicketedAislesPerLevel());
            case AT_COLLECT_LIMIT ->
                WareworksLang.chunkLoadingAtCollectLimit(WareworksConfig.maxCollectHoldAislesPerLevel());
            case TOO_MANY_CHUNKS -> WareworksLang.chunkLoadingTooMany(shown.chunkKeepChunks(),
                    WareworksConfig.maxChunksPerAisle());
            default -> WareworksLang.chunkLoadingNone(reason);
        };
    }

    // --- persistence and sync ------------------------------------------------------------------------------------

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket) {
            // Clients only need the bounded goggle summary; records and stock stay on the server.
            CompoundTag summaryTag = new CompoundTag();
            summary.write(summaryTag);
            tag.put(SUMMARY_TAG, summaryTag);
            return;
        }
        ControllerPersistence.writeLayout(tag, layout);
        // Only a warehouse that really bends writes anything here, so a straight aisle saves the bytes it always did.
        ControllerPersistence.writeNetwork(tag, layout, branchTable);
        // And only a warehouse somebody has named writes anything here, so a world from 0.7.0 saves byte for byte what
        // it did before the names existed (M25, issue #15).
        ControllerPersistence.writeNames(tag, names);
        ControllerPersistence.writeLocations(tag, membership, stock.readOnlyView(), registries);
        ControllerPersistence.writeRequests(tag, requests.requests(), worldPosition, registries);
        ControllerPersistence.writeProductionOrders(tag, productionOrders.all(), registries);
        // Only a warehouse with an optimizer order writes anything here, so every other saves what it did (issue #46).
        ControllerPersistence.writeOptimizerOrders(tag, optimizerOrders.all(), registries);
        // Only while a Recipe Selector hold waits for its unloaded station (ADR-085, I5): a restart in between must not
        // let that station go on with lost ingredients in its line.
        ControllerPersistence.writeSelectorHolds(tag, selectors.pendingHolds(), registries);
        // And what was last seen of each selector station, so an unloaded one's return input stays guarded across a
        // restart (re-review fix, I7). Only an aisle with a selector station writes anything here.
        ControllerPersistence.writeSelectorLastSeen(tag, selectors.lastSeen(), registries);
        // The aisle's stock rules are saved with the controller on purpose: a keeper's chunk can be unloaded while
        // this controller plans, and a rule that is read as "no rule" would store past a maximum or hand out a
        // reserve, which nothing ever undoes (AisleStockRules).
        ControllerPersistence.writeStockRules(tag, stockRules.saved(), registries);
        // The safety stop is saved with the rules and for the same reason: a restart must not quietly resume ordering
        // into a machine that already swallowed a batch (M15 part 2, issue #3).
        ControllerPersistence.writeStockPauses(tag, stockPauses, registries);
        // The fluids' own safety stop (issue #82), written only while one exists.
        ControllerPersistence.writeFluidPauses(tag, fluidPauses);
        // The one thing M19 saves, and only while it is set: the bound "this aisle may not hold its chunks again until
        // its work really changes" has to outlive this block entity instance, because the work it refuses does (§11.4).
        ControllerPersistence.writeChunkKeep(tag, chunkKeepGaveUp, chunkKeepFingerprint);
        // Only a warehouse with several cranes writes anything here, so one crane saves what it did up to 0.17.1
        // (issue #14).
        ControllerPersistence.writeCranes(tag, traffic.members(), traffic.known(), dispatch.memberJobs(),
                worldPosition, registries);
    }

    /**
     * The warehouse a save describes: the aisle at the dock from {@code Layout} — the only thing a world built before
     * M21 saved, and still the whole warehouse of every build that never bends — plus the further aisles and the
     * pinned lines from {@code Network}, if there are any (ADR-033).
     * <p>
     * A {@code Network} that does not describe a valid warehouse is dropped rather than trusted: the rails are
     * rediscovered on the first re-link anyway, so the worst a broken tag can cost is one straight aisle for a few
     * ticks, and the records that are read next refer to positions that really exist.
     */
    private WarehouseLayout savedWarehouse(CompoundTag tag, Direction facing,
                                           ControllerPersistence.SavedLayout saved) {
        BlockPos dockPos = worldPosition.relative(facing);
        NetworkGeometry single = NetworkGeometry.of(saved.geometry(), Headings.of(facing));
        ControllerPersistence.SavedNetwork network = ControllerPersistence.readNetwork(tag);
        branchTable.restore(network.lines());
        if (network.branches().isEmpty())
            return oneAisle(dockPos, facing, saved);
        try {
            List<BranchGeometry> branches = new ArrayList<>(network.branches().size() + 1);
            branches.add(single.firstBranch());
            branches.addAll(network.branches());
            NetworkGeometry geometry = new NetworkGeometry(branches, saved.geometry().height());
            return WarehouseLayout.of(dockPos, facing, geometry, Optional.of(aisleLetter()))
                    .withBranchLetters(network.letters());
        } catch (RuntimeException e) {
            Wareworks.LOGGER.warn("Could not read the saved warehouse of the controller at {}; keeping its first aisle",
                    worldPosition, e);
            branchTable.clear();
            return oneAisle(dockPos, facing, saved);
        }
    }

    /** The warehouse a save that describes one straight aisle means: the warehouse of every build up to 0.5.0. */
    private WarehouseLayout oneAisle(BlockPos dockPos, Direction facing, ControllerPersistence.SavedLayout saved) {
        return WarehouseLayout.single(BranchLayout.of(dockPos, facing, saved.geometry()).withLetter(aisleLetter()));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        aisleLetter.value = Mth.clamp(aisleLetter.value, AisleLetterBehaviour.FIRST_INDEX, AisleLetterBehaviour.LAST_INDEX);
        // The letter a name has to be carried off when the box is next scrolled (M25). Read back from the box, which
        // is saved, so no second value goes into the save file.
        carriedAisleLetter = aisleLetter();
        if (clientPacket) {
            summary = ControllerGoggleSummary.read(tag.getCompound(SUMMARY_TAG));
            return;
        }
        // Read unconditionally, and deliberately NOT gated on the layout the way the records, requests and orders
        // below are: names are labels a player wrote, not state derived from the rails, so they survive a dock that
        // was lost, moved or turned exactly as they survive a chunk unload (M25, issue #15). Rebuild the dock and the
        // labels are back. Only breaking the controller takes them away, with everything else it knows.
        names.copyFrom(ControllerPersistence.readNames(tag));
        Direction facing = facing();
        // Records are warehouse-local: a layout saved for another direction (e.g. a rotated structure) is dropped.
        layout = ControllerPersistence.readLayout(tag)
                .filter(saved -> saved.facing() == facing)
                .map(saved -> savedWarehouse(tag, facing, saved))
                .orElse(null);
        if (layout == null)
            branchTable.clear();
        status = statusOf(layout);
        clearAisleState();
        // M19: the give-up bound belongs to the work it refuses, so it is restored with that work and dropped whenever
        // the work is (a layout that was not saved, or was saved for another facing, drops the requests and orders too).
        ControllerPersistence.SavedChunkKeep savedChunkKeep = layout == null
                ? ControllerPersistence.SavedChunkKeep.NONE : ControllerPersistence.readChunkKeep(tag);
        chunkKeepGaveUp = savedChunkKeep.gaveUp();
        chunkKeepFingerprint = savedChunkKeep.workFingerprint();
        chunkKeepDirty = true;
        if (layout != null) {
            ControllerPersistence.SavedLocations saved = ControllerPersistence.readLocations(tag, registries);
            membership.restore(saved.records(), saved.misaligned());
            for (LocationRecord record : membership.records(LocationKind.STORAGE)) {
                stock.restore(record.position(), saved.stock().getOrDefault(record.position(), Map.of()));
                // Restored counts are unverified: inventories may have changed while unloaded, and a mirrored structure
                // keeps the facing but swaps the rack sides. Background snapshots verify them.
                pendingSnapshots.addBackground(record.position());
                // Filters are not saved either, and planning starts before the queue above is drained. Marking them
                // unread keeps the planner from reading "no entry" as "accepts everything" (AisleFilters, ADR-021).
                filters.markUnread(record.position());
            }
            // Port policies are not saved either, and a restored port is no "added" member, so nothing else would ever
            // ask it: a continuous port has to be found again after a load (M17, the M8 cold-cache lesson).
            for (LocationRecord record : membership.records(LocationKind.OUTPUT))
                ports.markUnread(record.position());
            // Requests belong to the saved layout; without it (or for another facing) they are dropped like the records.
            requests.restore(ControllerPersistence.readRequests(tag, worldPosition, registries));
            // Production orders belong to the saved layout like the requests do. Their deadlines are not saved, so
            // the first tick gives every restored order its full timeout again (§3.5) — and the same tick checks the
            // saved production plans, because a truncated save must not leave a step waiting for a parent that is not
            // there any more (M20, ProductionOrders#validatePlans).
            productionOrders.restore(ControllerPersistence.readProductionOrders(tag, registries));
            productionRestorePending = true;
            // Optimizer orders belong to the saved layout as well (issue #46). A trip of one that was on its way is saved
            // with its crane like any job, so it is finished after the load and still counted.
            optimizerOrders.restore(ControllerPersistence.readOptimizerOrders(tag, registries));
            // After clearAisleState, which forgot the old ones (ADR-085, I5).
            selectors.restorePendingHolds(ControllerPersistence.readSelectorHolds(tag, registries));
            selectors.restoreLastSeen(ControllerPersistence.readSelectorLastSeen(tag, registries));
            // Restored before the first tick, so the very first plan after a load already knows every maximum and
            // every reserve, even while the keepers themselves are still in unloaded chunks.
            stockRules.restore(ControllerPersistence.readStockRules(tag, registries));
            stockRules.setCap(WareworksConfig.maxStockRules());
            stockPauses.clear();
            stockPauses.putAll(ControllerPersistence.readStockPauses(tag, registries));
            fluidPauses.clear();
            fluidPauses.putAll(ControllerPersistence.readFluidPauses(tag));
            restockOutcomes = Map.of();
            restockMissing = Map.of();
            fluidRestockOutcomes = Map.of();
            fluidRestockMissing = Map.of();
        }
        // The cranes of a warehouse with several, with the last claim known of each, so a ledger built before every
        // dock is loaded again keeps an unloaded crane's blocks as an obstacle (issue #14, ADR-075 §13).
        ControllerPersistence.SavedCranes savedCranes = layout == null ? ControllerPersistence.SavedCranes.NONE
                : ControllerPersistence.readCranes(tag, worldPosition, registries);
        traffic.clear();
        if (layout != null) {
            traffic.configure(layout, savedCranes.members().isEmpty()
                    ? List.of(CraneMember.primary(layout.dock())) : savedCranes.members());
            traffic.restoreKnown(savedCranes.known());
        }
        dispatch.restoreMemberJobs(savedCranes.jobs());
        relinkRequested = true;
        stockRulesRefreshPending = true;
        homePointsRefreshPending = true;
        if (level instanceof ServerLevel && !isRemoved()) {
            // Data changed on a live block entity (e.g. /data merge): keep the registry in step.
            if (layout != null)
                WarehouseRegistry.register(level, worldPosition, layout);
            else
                WarehouseRegistry.unregister(level, worldPosition);
        }
    }
}
