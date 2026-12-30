package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlock;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.AisleChunkTickets;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.CraneMember;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseLayout;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneMembership;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.crane.head.InventoryGrabber;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.TerminalCraftOrderState;
import dev.wareworks.content.station.TerminalCraftOutcome;
import dev.wareworks.content.station.TerminalCraftResult;
import dev.wareworks.content.station.TerminalDoorRow;
import dev.wareworks.content.station.TerminalDoors;
import dev.wareworks.content.station.TerminalPreferences;
import dev.wareworks.content.station.TerminalRequestOutcome;
import dev.wareworks.content.station.WarehouseOptimizerBlock;
import dev.wareworks.content.station.WarehouseOptimizerBlockEntity;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.WarehouseOutputBlock;
import dev.wareworks.content.station.WarehouseOutputBlockEntity;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseInputBlockEntity;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.WarehouseCrafterFeederBlock;
import dev.wareworks.content.station.WarehouseCrafterFeederBlockEntity;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.production.CrafterPatternCheck;
import dev.wareworks.core.production.FeederStatus;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalMenu;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.content.storage.PalletEntity;
import dev.wareworks.content.storage.RackBayBlock;
import dev.wareworks.content.storage.RackBayBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.content.storage.WarehouseInterfaceBlockEntity;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crafting.CraftGrid;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.crane.CraneState;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.optimizer.OptimizerOrder;
import dev.wareworks.core.optimizer.OptimizerOrders;
import dev.wareworks.core.job.RequestKind;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.job.RetrievalRequest;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.port.DoorState;
import dev.wareworks.core.terminal.RequestAcknowledgement;
import dev.wareworks.core.terminal.ListOrderState;
import dev.wareworks.core.terminal.TerminalSort;
import dev.wareworks.network.TerminalCraftOrderPayload;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "robustness": the cases of {@code docs/warehouse-system.md} §8 that GameTests cannot reach, because GameTest
 * areas are force-loaded and a test server never quits to a title screen.
 * <p>
 * It builds one aisle far away from the world spawn (so its chunks really can unload), starts store jobs and then:
 * <ol>
 *   <li><b>a full rack bay broken while the crane carries items</b> (M28) — the load leaves as one pallet entity and
 *       the crane finishes the job without the location it was storing into. It runs <b>first</b>, so the pallet is on
 *       the floor for every phase below and a real chunk unload and a real world reload carry it;</li>
 *   <li><b>chunk round trip</b> — the camera flies far away until the aisle chunks unload while a job is running, waits,
 *       and comes back;</li>
 *   <li><b>save, quit and rejoin</b> — the world is saved in the middle of a job, the game returns to the title screen
 *       (which stops the integrated server) and opens the same world again;</li>
 *   <li><b>a craft fetch interrupted twice</b> (issue #24, slice 2, ADR-062) — the player presses Fetch at the
 *       terminal's crafting panel and walks away, and the one order then rides a chunk unload and a save, quit and
 *       rejoin, each in the middle of a crane trip, and still ends with exactly what it asked for in the buffer;</li>
 *   <li><b>an order to a package door interrupted twice</b> (M27, issue #18, ADR-065) — the player clicks goods to the
 *       warehouse's package door at the terminal and walks away, and the order rides a chunk unload and a save, quit
 *       and rejoin, each in the middle of a crane trip to the door, and ends with exactly what was ordered in the
 *       door's port and nothing in the terminal;</li>
 *   <li><b>a crafter feeder order interrupted twice</b> (issue #34, ADR-067) — a vanilla Crafter fed by a Warehouse
 *       Crafter Feeder crafts torches for an order, and the batch lying in the Crafter with its unused slots locked
 *       rides a chunk unload and a save, quit and rejoin; the order then completes with the Crafter's slots restored
 *       and the census on the craft ledger;</li>
 *   <li><b>two cranes in flight</b> (issue #14, ADR-075) — a second dock at the far end of the aisle facing back, with an
 *       input of its own beside it, makes the warehouse one of two cranes; with both carrying, the world is saved, quit
 *       and rejoined and the chunks round-trip, and both claims come back with no block shared; the second dock is
 *       broken mid job (its head drops and is counted, the warehouse is one crane again and the first dock's save
 *       carries nothing of several cranes), placed again, and a rail closed between its machine and its dock while it
 *       carries (it is stranded, finishes on the warehouse's side and rejoins once the rail is open); then the phase
 *       takes the second dock and its input down again, so the phases after it see the warehouse they always saw;</li>
 *   <li><b>package mode</b> (issue #40, ADR-086) — the switch is written into this world's own {@code serverconfig}
 *       while the world is closed, and read at the rejoin; a loose stack offered to the input is refused whole, sealed
 *       boxes are stored, and an address order of {@value #PM_BOXES} boxes to the package door rides a chunk unload and a
 *       save, quit and rejoin, each in the middle of a crane trip, with every box followed as itself
 *       ({@link SceneItemCensus#boxes}); then the switch is taken out of the file again and the next world load is
 *       back to normal, so the phase after it sees the warehouse it always saw;</li>
 *   <li><b>blocks broken at defined moments</b> — the controller is broken while the crane carries items, and later the
 *       dock itself, which drops the handling head at the dock.</li>
 * </ol>
 * After every step it counts <b>every item of the scene</b> ({@link SceneItemCensus}: inventories, station buffers,
 * handling head, dropped item entities, Create packages and pallets) <b>and every millibucket of it</b>
 * ({@link SceneFluidCensus}: tanks and the fluid inside container items), and logs one {@code robustness PASS} or
 * {@code robustness FAIL} line. The two are asserted <b>together</b>, because they do not conserve separately: a
 * container exchange moves fluid out of an item and into a tank, so only the joint assertion can tell a real transfer
 * from a lost bucket. A FAIL throws, so the harness writes a crash report and the Gradle task
 * {@code runRobustnessTest} exits non-zero. Screenshots are incidental here; the logs are the evidence.
 * <p>
 * One of the ten storage locations is a <b>rack bay</b> rather than a chest behind an interface, filled before the
 * warehouse is ready, so every phase above carries a bay through it as well as a foreign inventory. Another is a
 * <b>fluid bay</b> with lava in it, and the crane performs one real <b>container exchange</b> into it before the
 * phases above begin (M30, issue #21) — so a tank, a filled container and the one move that legitimately turns one
 * item into another all ride the chunk unload, the world reload, the chunk hold and the broken blocks.
 * <p>
 * A <b>warehouse terminal</b> stands beside the input from the start, so every phase carries an output-style member
 * and its buffer as well, and so does a <b>package door</b> (M27): a requesting warehouse port across the aisle with a
 * Create Packager at its back and a sign that names it. Its craft order is <b>saved with the terminal</b> and keeps the crane working with nobody at
 * the screen, so a chunk unload or a world reload in the middle of one is a real risk, and it gets a phase of its own.
 */
public final class RobustnessVisualScenario implements VisualScenario {
    public static final String NAME = "robustness";

    private static final Direction AISLE = Direction.EAST;
    /**
     * Build site, far outside the spawn chunks: the world spawn keeps a radius of about 11 chunks permanently loaded
     * ({@code TicketType.START}), so an aisle at spawn could never unload.
     */
    private static final int BUILD_X = 512;
    private static final int BUILD_Z = 512;
    /**
     * Where the camera goes to drop every chunk ticket of the aisle: far beyond the client's view distance (8 chunks
     * here), but close enough that the trip does not generate and then save a huge amount of new terrain.
     */
    private static final int AWAY_X = 1500;
    private static final int AWAY_Z = 1500;
    /** Spectator flight height for the teleports (the scenario's own camera views are set by the pass). */
    private static final double CAMERA_Y = 90.0;
    /** Any y inside the build height, for the "is the build site loaded" probe. */
    private static final int LOADED_PROBE_Y = 0;

    private static final int RAILS = 6;
    private static final int MOTOR_RPM = 128;
    private static final int STORAGE_FIRST_POSITION = 2;
    private static final RackPosition INPUT = RackPosition.of(0, 0, Side.RIGHT);
    private static final int CLEAR_MARGIN = 3;
    private static final int CLEAR_HEIGHT = 6;
    /** Blocks added around the rack bounds for the census box, so dropped items are inside it. */
    private static final double CENSUS_MARGIN = 3.0;

    /**
     * The robustness run waits for chunk unloads and a world reload, so it needs more than the default run budget. It
     * stays well below ten minutes, so the watchdog always fires before any CI or tool timeout around the Gradle task.
     */
    private static final long RUN_TIMEOUT_MILLIS = 9L * 60L * 1000L;
    private static final int CHUNK_TIMEOUT_TICKS = 1200;
    private static final int UNLOAD_TIMEOUT_TICKS = 2400;
    private static final int SCENE_READY_TIMEOUT_TICKS = 600;
    private static final int JOB_TIMEOUT_TICKS = 2400;
    /** Ticks the scene stays unloaded before the camera returns. */
    private static final int UNLOADED_TICKS = 100;
    /** Ticks observed after a block was broken mid job. */
    private static final int BROKEN_OBSERVE_TICKS = 60;
    /** Ticks for dropped item entities to exist and settle before they are counted. */
    private static final int DROP_SETTLE_TICKS = 20;
    /** Aisles allowed to hold their chunks while the chunk-hold phase runs (M19, issue #10). */
    private static final int HOLD_AISLES = 4;
    /**
     * Long enough for the configured release linger plus the controller's own bounded re-check. The phase uses the
     * shipped {@code releaseDelayTicks}, so the release it waits for is the one a real server would see.
     */
    private static final int HOLD_RELEASE_TIMEOUT_TICKS = 1200;

    private static final int STACK = 64;

    /**
     * The one storage location that is a <b>rack bay</b> rather than a chest behind an interface (M28, issue #20): the
     * far end of the left side, so the crane really has to drive there. A bay <i>is</i> the location, so the storage
     * count is unchanged — no chest and no interface stand at this position.
     */
    private static final RackPosition BAY = RackPosition.of(RAILS, 0, Side.LEFT);
    /**
     * A <b>fluid</b> bay among the storage locations (M30, issue #21), on the other side than the rack bay so the two
     * share no upright and neither phase can be read as the other's doing. It replaces an interface rather than being
     * added, so the storage count of {@link #sceneReady} is unchanged.
     */
    private static final RackPosition FLUID_BAY = RackPosition.of(4, 0, Side.RIGHT);
    /** What the fluid bay holds before anything moves, so the fluid baseline already has a tank in it. */
    private static final int FLUID_BAY_PREFILL_MB = FluidType.BUCKET_VOLUME;
    /** The container the crane exchanges into the bay, and what comes back. */
    private static final ItemKey FILLED_BUCKET = ItemKey.of(Items.LAVA_BUCKET);
    private static final ItemKey EMPTY_BUCKET = ItemKey.of(Items.BUCKET);
    private static final FluidKey BAY_FLUID = FluidKey.of(Fluids.LAVA);
    /** What the bay holds, and what the broken-bay phase feeds in so the crane consolidates into the bay. */
    private static final Item BAY_ITEM = Items.DIAMOND;
    /** The bay's load before the warehouse exists: more than one {@code ItemStack} could ever carry. */
    private static final int BAY_LOAD = 2 * STACK;

    /**
     * The warehouse terminal of the craft fetch phase (issue #24, slice 2): beside the input, before the first storage
     * location, where neither the store gate nor any other phase sends anything.
     */
    private static final RackPosition TERMINAL = RackPosition.of(1, 0, Side.RIGHT);
    private static final ItemKey PLANK = ItemKey.of(Items.OAK_PLANKS);
    private static final ItemKey TABLE = ItemKey.of(Items.CRAFTING_TABLE);
    /** Four planks in a square: a crafting table. */
    private static final CraftGrid<ItemKey> TABLE_GRID = CraftGrid.of(PLANK, PLANK, null, PLANK, PLANK);
    private static final int PLANKS_PER_TABLE = 4;
    /**
     * The crafts the fetch is for: 320 planks, five crane trips of one stack with the shipped grabber, so a trip is
     * still under way for the save after the chunk round trip, and more are left after the rejoin.
     */
    private static final int FETCH_CRAFTS = 80;
    private static final long FETCH_PLANKS = (long) FETCH_CRAFTS * PLANKS_PER_TABLE;
    /** Planks stored before the fetch: one stack more than it takes, so the racks keep some. */
    private static final int PLANK_STACKS = 6;
    private static final long PLANK_STOCK = (long) PLANK_STACKS * STACK;
    /** Trips the fetch must take at least: one cut by the chunk unload, one by the save, and one after the rejoin. */
    private static final int FETCH_MIN_TRIPS = 3;

    /**
     * The package door of the door order phase (M27, issue #18): a requesting warehouse port opposite the terminal,
     * before the first storage location, with its Packager one block further out and the sign beside the Packager.
     */
    private static final RackPosition DOOR = RackPosition.of(1, 0, Side.LEFT);
    private static final String DOOR_ADDRESS = "Robustness Door";
    /** What the door order phase stores and orders out to the door: an item no other phase moves. */
    private static final ItemKey DOOR_ITEM = ItemKey.of(Items.GLOWSTONE_DUST);
    /** Three crane trips of one stack with the shipped grabber: one cut by the chunk unload, one by the save. */
    private static final int DOOR_STACKS = 3;
    private static final int DOOR_ORDER = DOOR_STACKS * STACK;

    /** The order and the two items whose request counts have to survive the save, quit and rejoin (M24, issue #17). */
    private static final TerminalSort PREFERRED_SORT = TerminalSort.USED;
    private static final Item PREFERRED_ITEM = Items.AMETHYST_SHARD;
    private static final Item SECOND_ITEM = Items.QUARTZ;

    /** Items fed into the input before each phase; fresh stacks, so the expectation and the world cannot share one. */
    private static List<ItemStack> firstFill() {
        return List.of(new ItemStack(Items.IRON_INGOT, STACK), new ItemStack(Items.COPPER_INGOT, STACK));
    }

    private static List<ItemStack> secondFill() {
        return List.of(new ItemStack(Items.GOLD_INGOT, STACK), new ItemStack(Items.REDSTONE, STACK));
    }

    /**
     * The fill of the chunk-hold phase (M19): its own item type, like every other phase's. Four stacks, so the crane is
     * still working {@link #UNLOADED_TICKS} after the camera left; one stack finished in about 30 ticks, and a hold that
     * ends before an unheld aisle would have unloaded proves nothing.
     */
    private static List<ItemStack> chunkHoldFill() {
        return List.of(new ItemStack(Items.EMERALD, STACK), new ItemStack(Items.EMERALD, STACK),
                new ItemStack(Items.EMERALD, STACK), new ItemStack(Items.EMERALD, STACK));
    }

    /** The fill of the broken-bay phase: the bay's own item, so the crane consolidates into the bay it is about to lose. */
    private static List<ItemStack> bayFill() {
        return List.of(new ItemStack(BAY_ITEM, STACK));
    }

    /** The job the broken-bay phase hands on to the chunk round trip, which needs one that is already running. */
    private static List<ItemStack> bayTailFill() {
        return List.of(new ItemStack(Items.BRICK, STACK));
    }

    private static List<ItemStack> thirdFill() {
        return List.of(new ItemStack(Items.LAPIS_LAZULI, STACK));
    }

    private static List<ItemStack> fourthFill() {
        return List.of(new ItemStack(Items.COAL, STACK));
    }

    /** What the door order phase stores first, so the order has something to take out of the racks. */
    private static List<ItemStack> doorFill() {
        List<ItemStack> stacks = new ArrayList<>(DOOR_STACKS);
        for (int i = 0; i < DOOR_STACKS; i++)
            stacks.add(DOOR_ITEM.toStack(STACK));
        return stacks;
    }

    /** What the craft fetch phase stores first, so the fetch has something to take out of the racks. */
    private static List<ItemStack> plankFill() {
        List<ItemStack> stacks = new ArrayList<>(PLANK_STACKS);
        for (int i = 0; i < PLANK_STACKS; i++)
            stacks.add(PLANK.toStack(STACK));
        return stacks;
    }

    /**
     * The crafter feeder of the feeder phase (issue #34, ADR-067), one level up beside the dock on the left, above the
     * door's sign: the production station at level 1, the feeder behind it facing up, the vanilla Crafter above the
     * feeder behind level 2, and the warehouse input the Crafter outputs into at level 2. A creative motor beside the
     * feeder turns it, slowly while the order is interrupted, so a batch still lies in the Crafter for both
     * interruptions.
     */
    private static final RackPosition FEEDER_STATION = RackPosition.of(0, 1, Side.LEFT);
    private static final RackPosition FEEDER_RETURN = RackPosition.of(0, 2, Side.LEFT);
    private static final ItemKey FEEDER_COAL = ItemKey.of(Items.COAL);
    private static final ItemKey FEEDER_STICK = ItemKey.of(Items.STICK);
    private static final ItemKey FEEDER_TORCH = ItemKey.of(Items.TORCH);
    private static final int TORCHES_PER_RUN = 4;
    /** Runs of the feeder order: one batch, since a stack of coal and of sticks fits a Crafter slot each. */
    private static final int FEEDER_RUNS = 16;
    /** 1 RPM: a run every 256 ticks, so the batch is still in the Crafter at both interruptions. */
    private static final int FEEDER_SLOW_RPM = 1;
    /** The fastest pace, for the runs that are left after the rejoin. */
    private static final int FEEDER_FAST_RPM = 64;
    private static final int TOP_LEFT = 0;
    private static final int MIDDLE_LEFT = 3;

    /** The coal and the sticks of the feeder order. */
    private static List<ItemStack> feederFill() {
        return List.of(FEEDER_COAL.toStack(FEEDER_RUNS), FEEDER_STICK.toStack(FEEDER_RUNS));
    }

    private static final CameraView AFTERMATH = CameraView.of("aftermath", 9.5, 6.0, 6.5, 3.0, 1.0, 0.5);

    /** Set by a server step, read by later server steps (and the shot status on the client). */
    private volatile Map<ItemKey, Long> expected = Map.of();
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    private volatile String lastStep = "not started";
    /**
     * The dock's block entity before the camera flies away. A chunk that really unloads marks it removed and builds a
     * new instance from the save when it loads again, which is what this phase has to prove: {@code isLoaded} alone can
     * flip while the block entity is still the same object.
     */
    private volatile StackerCraneBlockEntity dockBeforeUnload;
    /**
     * 1 once the rack bay has been broken, so that {@link #sceneReady} expects one storage location fewer afterwards.
     * A bay <b>is</b> the location, so breaking it really does take one away — unlike breaking the chest behind an
     * interface, which leaves the interface standing.
     */
    private volatile int bayBroken;
    /** 1 while the fluid phase's own production station stands ({@link #FLUID_STATION}), else 0. */
    private volatile int extraStations;
    /** Storage locations a phase added and left standing: the water bay of the fluid io phase (issue #77). */
    private volatile int extraStorage;

    /** The fluid census every step is asserted against, in millibuckets per fluid ({@link SceneFluidCensus}). */
    private volatile Map<FluidKey, Long> expectedFluid = Map.of();
    /** What the fluid bay held when a fill trip phase began (M31), to prove it gave exactly one bucket's worth. */
    private volatile int fillBayBefore;

    /**
     * The terminal and the controller before the camera flies away during the craft fetch: like
     * {@link #dockBeforeUnload}, a chunk that really unloads marks them removed, and what they held at that moment is
     * exactly what their chunks saved.
     */
    private volatile WarehouseTerminalBlockEntity terminalBeforeUnload;
    private volatile WarehouseControllerBlockEntity controllerBeforeUnload;
    /**
     * The craft order the last interruption has to give back: as its chunk saved it (chunk round trip), or as it stood
     * when the world was saved (save, quit and rejoin).
     */
    private volatile TerminalCraftOrderState fetchBefore = TerminalCraftOrderState.NONE;
    /** What the door order had delivered into the door's port when the last interruption began. */
    private volatile int doorDeliveredBefore;

    /** The feeder before the camera flies away during the feeder order; see {@link #dockBeforeUnload}. */
    private volatile WarehouseCrafterFeederBlockEntity feederBeforeUnload;
    /** The production order the feeder serves in the feeder phase. */
    private volatile UUID feederOrder;
    /** Torch crafts the census has accounted for so far ({@link #feederCensus}). */
    private volatile int feederCrafted;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void setup(VisualScript script) {
        script.client("robustness: give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "robustness run"))
                .server("robustness: move the camera to the build site", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the build site is loaded",
                        (server, context) -> server.overworld().isLoaded(new BlockPos(BUILD_X, LOADED_PROBE_Y, BUILD_Z)),
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: clear the area and place the creative motor", this::placeMotor)
                .server("robustness: build dock, rails, controller, input, terminal and storage", this::buildAisle)
                .serverUntil("robustness: wait until the controller is ready with every member", this::sceneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: fill the input and take the baseline census", this::fillAndBaseline)
                .server("robustness: power the crane", this::powerOn)
                .serverUntil("robustness: wait until the crane carries items", this::craneCarries, JOB_TIMEOUT_TICKS);

        // The container exchange goes first, for the reason the broken bay goes second: what it leaves behind - lava
        // in a tank and an empty bucket as ordinary stock - then rides every phase below and is counted by every
        // census after it. It also leaves the crane idle, which costs nothing: every phase below starts with a fill
        // of its own.
        containerExchange(script);
        // The fill trip goes right after it (M31, issue #21): the drain left an empty bucket on a shelf and lava in the
        // bay, which is exactly what a fill needs, and both fill phases leave the terminal's buffer empty again.
        fillAcrossChunkUnload(script);
        fillAcrossSaveAndRejoin(script);

        // The bay goes next on purpose: the pallet it leaves then rides the chunk round trip, the save, quit and
        // rejoin and the chunk hold, and is counted by every census after it. "Persists across save, reload and chunk
        // unload" is thereby proved by a real unload and a real world reload rather than only by a save-data round
        // trip in a GameTest.
        brokenBay(script);
        chunkRoundTrip(script);
        saveAndReload(script);
        craftFetch(script);
        doorOrder(script);
        feederOrder(script);
        chunkHold(script);
        mergeOrder(script);
        twoCranesInFlight(script);
        packageMode(script);
        // Last of the controller phases, after package mode: a finished order with a container leaves that mode's drain
        // rule an allowance for the empty bucket that came back while the mode was off, so no phase after it may read it.
        fluidSupplyInFlight(script);
        // Right after it, on the same rack position: the tank route of the same lava pattern (issue #70, ADR-093).
        tankInFlight(script);
        // Right after it: the tank route of the Fluid Intake and the Fluid Output (issue #77, ADR-094).
        fluidIoInFlight(script);
        // Right after it, on the same rack positions: a fluid made by a pattern (issue #82, ADR-096).
        fluidResultInFlight(script);
        // Right after it, on the same rack positions: a Fluid Output pulse that makes its fluid (issue #84, ADR-098).
        fluidOutputMakeInFlight(script);
        brokenBlocks(script);

        script.client("robustness: every step passed",
                context -> LOGGER.info(PREFIX + "robustness: ALL STEPS PASSED (last step: {})", lastStep));
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        // The evidence of this scenario is the census in the log; one shot per pass documents the end state.
        script.shotFrom(AFTERMATH, "scene");
    }

    @Override
    public String status(VisualContext context) {
        String crane = clientCrane(context).map(be -> {
            CraneState<?, ?> state = be.craneState();
            CranePose pose = state.pose();
            return String.format(Locale.ROOT, "posX=%.2f posY=%.2f phase=%s held=%d", pose.x(), pose.y(), state.phase(),
                    be.goggleInfo().heldCount());
        }).orElse("crane=gone");
        return crane + " step=" + lastStep;
    }

    // --- phases ------------------------------------------------------------------------------------------------------

    /**
     * <b>The crane's container exchange, with both censuses around it</b> (M30, issue #21): a filled bucket arrives at
     * the input, the crane carries it to the fluid bay, the bay drains it, and the empty bucket is shelved as ordinary
     * stock.
     * <p>
     * This is the one move in the mod under which an item legitimately becomes a different item, and it is the reason
     * the two censuses are asserted jointly: the <b>fluid</b> expectation does not change at all across it — 1 000 mB
     * inside a bucket and 1 000 mB in a tank are the same millibuckets — while the item expectation changes by exactly
     * one swap, declared through {@link SceneItemCensus#exchanged}, which verifies it against the game's own emptying
     * routine so a scenario cannot declare a swap the game would not make.
     * <p>
     * The <b>plan</b> is the real one: no job is handed over here. The store gate sends a container of a bay's fluid
     * to that bay, so dropping a lava bucket into the input is the whole instruction — which is what makes this a test
     * of the loop a player drives rather than of the primitive alone.
     */
    private void containerExchange(VisualScript script) {
        script.serverUntil("robustness: wait until the first fill is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the container exchange",
                        (server, context) -> census(server, "the first fill was stored"))
                .server("robustness: put a filled bucket into the input", this::feedFilledBucket)
                .serverUntil("robustness: wait until the bay drained the bucket the crane brought it",
                        this::bayHoldsTheExchange, JOB_TIMEOUT_TICKS)
                .server("robustness: census right after the container exchange", (server, context) -> {
                    expected = SceneItemCensus.exchanged(expected, FILLED_BUCKET, EMPTY_BUCKET, 1);
                    census(server, "a filled bucket became fluid in a bay and an empty container in the head");
                })
                .serverUntil("robustness: wait until the empty container is shelved", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after the empty container was shelved",
                        (server, context) -> census(server, "the empty container was shelved as ordinary stock"));
    }

    /**
     * <b>A fill trip survives its aisle's chunks unloading and loading again while it carries an empty container to the
     * bay</b> (M31, issue #21, ADR-073). The player asks the terminal for one bucket of lava; once the crane has picked
     * the empty bucket the motor stops, so the machine stands with the empty in its head, the camera flies away until
     * the dock really unloaded, comes back and the motor runs again. The bucket must arrive filled at the terminal, the
     * bay must have given exactly one bucket's worth, and both censuses must agree at every step — the fill declared
     * through {@link SceneItemCensus#filled}.
     */
    private void fillAcrossChunkUnload(VisualScript script) {
        script.server("robustness: census before the fill trip",
                        (server, context) -> census(server, "before the fill trip"))
                .server("robustness: ask the terminal for one bucket of lava", this::requestOneBucketOfLava)
                .serverUntil("robustness: wait until the crane carries the empty bucket to the bay, then stop the motor",
                        (server, context) -> stopWhenCarryingForFill(server, context, EMPTY_BUCKET), JOB_TIMEOUT_TICKS)
                .server("robustness: move the camera far away", (server, context) -> {
                    fillBayBefore = fluidBay(server, context).millibuckets();
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the fill trip really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the fill trip was read from the save again", (server, context) -> {
                    assertDockWasReloaded(server, context);
                    if (!carriesForFill(server, context, EMPTY_BUCKET))
                        throw new VisualTestException("the reloaded crane is not carrying the empty bucket of a fill trip"
                                + " any more: " + crane(server, context).currentJob());
                })
                .server("robustness: census after the chunk round trip during the fill trip",
                        (server, context) -> census(server, "chunk unload and reload while a fill carried an empty"))
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the filled bucket reached the terminal", this::fillDelivered,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after the fill trip", (server, context) -> {
                    expected = SceneItemCensus.filled(expected, EMPTY_BUCKET, FILLED_BUCKET, 1);
                    census(server, "one empty bucket became one lava bucket at the terminal");
                    assertBayGaveOneBucket(server, context, "chunk unload and reload while a fill trip carried an "
                            + "empty container to the bay");
                })
                .server("robustness: take the lava bucket out of the terminal", this::takeLavaBucket);
    }

    /**
     * <b>A fill trip survives a real save, quit to title and rejoin while the filled container is on its way</b> to the
     * station that asked (M31, issue #21, ADR-073). An empty bucket is stored first, the terminal asks for one bucket of
     * lava, and once the bay has filled it the motor stops, so the machine stands with the lava bucket in its head while
     * the world is saved, left and opened again. The bucket must then arrive at the terminal.
     */
    private void fillAcrossSaveAndRejoin(VisualScript script) {
        script.server("robustness: store an empty bucket for the second fill",
                        (server, context) -> refill(server, context, List.of(EMPTY_BUCKET.toStack(1))))
                .serverUntil("robustness: wait until the empty bucket is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the second fill trip",
                        (server, context) -> census(server, "an empty bucket was stored for the second fill"))
                .server("robustness: ask the terminal for one more bucket of lava", this::requestOneBucketOfLava)
                .serverUntil("robustness: wait until the crane carries the filled bucket to the terminal, then stop "
                        + "the motor", (server, context) -> stopWhenCarryingForFill(server, context, FILLED_BUCKET),
                        JOB_TIMEOUT_TICKS)
                .server("robustness: save the world while the filled bucket is on its way",
                        (server, context) -> {
                            expected = SceneItemCensus.filled(expected, EMPTY_BUCKET, FILLED_BUCKET, 1);
                            census(server, "the bay filled the bucket before the save");
                            fillBayBefore = fluidBay(server, context).millibuckets() + FluidType.BUCKET_VOLUME;
                            server.saveEverything(true, true, true);
                        });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the fill trip came back after the rejoin", (server, context) -> {
                    if (!carriesForFill(server, context, FILLED_BUCKET))
                        throw new VisualTestException("after the rejoin the crane is not carrying the filled bucket of "
                                + "a fill trip: " + crane(server, context).currentJob());
                })
                .server("robustness: census after save, quit and rejoin during the fill trip",
                        (server, context) -> census(server, "save, quit and rejoin while a filled container was on "
                                + "its way"))
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the filled bucket reached the terminal after the rejoin",
                        this::fillDelivered, JOB_TIMEOUT_TICKS)
                .server("robustness: census after the second fill trip", (server, context) -> {
                    census(server, "the filled bucket arrived after the rejoin");
                    assertBayGaveOneBucket(server, context, "save, quit and rejoin while a filled container was on "
                            + "its way");
                })
                .server("robustness: take the lava bucket out of the terminal", this::takeLavaBucket);
    }

    /** A fill request of one lava bucket at the terminal, made as the player's click makes it (one portion). */
    private void requestOneBucketOfLava(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controller(server, context);
        RequestResult result = controller.requestFillContainers(layout(context.origin()).rackPos(TERMINAL),
                FILLED_BUCKET, 1, RequestQueue.NO_AMOUNT_LIMIT, StockAccess.PLAYER);
        if (!result.isAccepted() || result.request().orElseThrow().kind() != RequestKind.FILL)
            throw new VisualTestException("the terminal's fill request for one bucket of lava was refused: " + result);
        LOGGER.info(PREFIX + "robustness: asked for one bucket of lava; the bay holds {} mB",
                fluidBay(server, context).millibuckets());
    }

    /**
     * Whether the crane carries a fill trip's container of {@code key}: the empty one on its way to the bay, or the
     * filled one on its way to the terminal. Any phase counts: a shelf straight across the aisle from the bay is no
     * travel at all, so the machine may go from the pick to the bay without a single tick of {@code TRAVEL_TO_TARGET}.
     */
    private boolean carriesForFill(MinecraftServer server, VisualContext context, ItemKey key) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.currentJob().filter(job -> job.type() == JobType.FILL && job.picked() && job.key().equals(key)
                && job.requestId().isPresent()).isPresent() && crane.heldItems().count(key) == 1;
    }

    /**
     * {@link #carriesForFill}, and when it holds, the motor stops in the same tick: the machine then stands with that
     * container in its head for as long as the phase needs, instead of finishing the stop before the next step runs.
     */
    private boolean stopWhenCarryingForFill(MinecraftServer server, VisualContext context, ItemKey key) {
        if (!carriesForFill(server, context, key))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        LOGGER.info(PREFIX + "robustness: the crane carries {} for a fill trip ({}); the motor stops",
                key, crane(server, context).craneState().phase());
        return true;
    }

    /** The filled bucket is in the terminal, the request is served and the crane is idle and empty. */
    private boolean fillDelivered(MinecraftServer server, VisualContext context) {
        return terminal(server, context).bufferedItems().count(FILLED_BUCKET) == 1
                && controller(server, context).openRequests().isEmpty() && craneIdleAndEmpty(server, context);
    }

    /** The bay gave exactly one bucket's worth of lava since {@link #fillBayBefore}; logs the PASS line. */
    private void assertBayGaveOneBucket(MinecraftServer server, VisualContext context, String what) {
        int now = fluidBay(server, context).millibuckets();
        if (fillBayBefore - now != FluidType.BUCKET_VOLUME)
            throw new VisualTestException("the bay went from " + fillBayBefore + " mB to " + now + " mB for one bucket");
        LOGGER.info(PREFIX + "robustness: PASS {}: the bay went from {} mB to {} mB for the one lava bucket delivered, "
                + "census {}, fluid {} mB", what, fillBayBefore, now, SceneItemCensus.describe(expected),
                SceneFluidCensus.describe(expectedFluid));
    }

    /**
     * The player takes the delivered lava bucket out of the terminal, so the buffer is empty for the phases after this
     * one; it leaves the census with the lava inside it.
     */
    private void takeLavaBucket(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        IItemHandler buffer = terminal.externalHandler();
        int taken = 0;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            if (FILLED_BUCKET.matches(buffer.getStackInSlot(slot)))
                taken += buffer.extractItem(slot, 1, false).getCount();
        }
        if (taken != 1 || !terminal.bufferedItems().isEmpty())
            throw new VisualTestException("the terminal held " + taken + " lava bucket(s) and "
                    + terminal.bufferedItems().keys() + " besides");
        expected = SceneItemCensus.plus(expected, FILLED_BUCKET, -1);
        expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, -FluidType.BUCKET_VOLUME);
        census(server, "the player took the lava bucket out of the terminal");
    }

    private static FluidBayBlockEntity fluidBay(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(FLUID_BAY);
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(server.overworld(), pos);
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + pos + " is gone");
        return bay;
    }

    /** A running job survives the chunks of its aisle unloading and loading again. */
    private void chunkRoundTrip(VisualScript script) {
        script.server("robustness: remember the dock block entity and move the camera far away", (server, context) -> {
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks really unload", this::dockUnloaded,
                        UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the dock was read from the save again", this::assertDockWasReloaded)
                .server("robustness: census after the chunk round trip",
                        (server, context) -> census(server, "chunk unload and reload while a job ran"))
                .serverUntil("robustness: wait until the interrupted job finished", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after the interrupted job finished",
                        (server, context) -> census(server, "the job finished after the chunk round trip"));
    }

    /** A running job survives a real save, quit to title and rejoin. */
    private void saveAndReload(VisualScript script) {
        script.server("robustness: refill the input", (server, context) -> refill(server, context, secondFill()))
                .serverUntil("robustness: wait until the crane carries items again", this::craneCarries,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: choose a terminal order and count requests for the player",
                        this::writeTerminalPreferences)
                .server("robustness: save the world in the middle of the job",
                        (server, context) -> server.saveEverything(true, true, true));
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: the player's terminal order and request counts came back",
                        this::assertTerminalPreferences)
                .server("robustness: census after save, quit and rejoin",
                        (server, context) -> census(server, "save, quit and rejoin during a job"))
                .serverUntil("robustness: wait until the resumed job finished", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after the resumed job finished",
                        (server, context) -> census(server, "the job resumed after the reload"));
    }

    /**
     * <b>A craft fetch survives a chunk unload and a save, quit and rejoin</b> (issue #24, slice 2, ADR-062,
     * {@code docs/warehouse-system.md} §8.1).
     * <p>
     * The player stands at the terminal, presses Fetch for {@value #FETCH_CRAFTS} crafting tables through the menu's
     * own payload entry ({@link WarehouseTerminalMenu#submitCraftOrder}) and walks away: from then on the craft order
     * is the only thing that keeps the crane busy, and it lives in the terminal's save data and in the controller's
     * request queue, two block entities in two different chunks. The phase then
     * <ol>
     * <li>flies the camera away while the crane carries planks for it and waits until the dock, the terminal
     * <b>and</b> the controller have really been unloaded, comes back, and requires a <b>new</b> terminal block entity
     * whose order is the one its chunk saved: still open, the same grid and crafts, the same amount wanted, and nothing
     * delivered forgotten;</li>
     * <li>waits for a <b>later</b> trip — the one the unload cut has arrived — saves the world while the crane carries
     * it, quits to the title screen, rejoins and requires the same of the order read back from disk;</li>
     * <li>waits until the order is done and requires that the buffer holds <b>exactly</b> the planks it asked for and
     * nothing else, that no request to the terminal is left, and that the racks kept the rest.</li>
     * </ol>
     * The exact buffer is what makes the phase worth having: a delivery credited twice ends the order early with too
     * few planks, one never credited makes the order ask again and brings too many, and either way the census alone
     * would still read PASS. Both censuses are taken after every interruption as in every other phase.
     */
    private void craftFetch(VisualScript script) {
        script.server("robustness: store planks for the craft fetch",
                        (server, context) -> refill(server, context, plankFill()))
                .serverUntil("robustness: wait until the planks are stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the craft fetch",
                        (server, context) -> census(server, "the planks for the craft fetch were stored"))
                .server("robustness: fetch the ingredients for crafting tables at the terminal and walk away",
                        this::startCraftFetch)
                .serverUntil("robustness: wait until the crane carries planks for the craft fetch",
                        this::craneCarriesForFetch, JOB_TIMEOUT_TICKS)
                .server("robustness: remember dock, terminal and controller and move the camera far away",
                        (server, context) -> {
                            dockBeforeUnload = crane(server, context);
                            terminalBeforeUnload = terminal(server, context);
                            controllerBeforeUnload = controller(server, context);
                            moveAway(server, context);
                        })
                .serverUntil("robustness: wait until the aisle chunks with the craft fetch really unload",
                        this::fetchUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the craft fetch was read from the save again", (server, context) -> {
                    if (terminal(server, context) == terminalBeforeUnload)
                        throw new VisualTestException("the terminal block entity was never unloaded and read again");
                    fetchBefore = terminalBeforeUnload.craftOrderState();
                    assertFetchCameBack(server, context, "the chunk round trip");
                })
                .server("robustness: census after the chunk round trip during the craft fetch",
                        (server, context) -> census(server, "chunk unload and reload while a craft fetch ran"))
                .serverUntil("robustness: wait until the crane carries planks of a later trip",
                        this::craneCarriesLaterTrip, JOB_TIMEOUT_TICKS)
                .server("robustness: save the world in the middle of the craft fetch", (server, context) -> {
                    fetchBefore = requireTripsLeft(server, context);
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the craft fetch came back after the rejoin",
                        (server, context) -> assertFetchCameBack(server, context, "the save, quit and rejoin"))
                .server("robustness: census after save, quit and rejoin during the craft fetch",
                        (server, context) -> census(server, "save, quit and rejoin while a craft fetch ran"))
                .serverUntil("robustness: wait until the resumed craft fetch finished", this::craftFetchDone,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: the buffer holds exactly what the craft fetch asked for",
                        this::assertFetchDelivered)
                .server("robustness: census after the resumed craft fetch finished",
                        (server, context) -> census(server, "the craft fetch finished after both interruptions"));
    }

    /**
     * <b>An order to a package door survives a chunk unload and a save, quit and rejoin</b> (M27, issue #18, ADR-065,
     * {@code docs/warehouse-system.md} §3.4.6).
     * <p>
     * The player stands at the terminal, sees the door in the screen's rows, clicks {@value #DOOR_ORDER} items to it
     * through the menu's own payload entry and walks away. The order is an ordinary request whose destination is the
     * door's port: it lives in the controller's request queue and in the crane's job, nothing of it in the terminal. The
     * phase then flies the camera away while the crane carries the first trip to the door, comes back once the dock and
     * the controller have really been unloaded, and requires the request read back from the controller's save, with
     * everything delivered so far in the port; waits for a later trip, saves the world while the crane carries it,
     * quits, rejoins and requires the same again; and finally requires exactly the ordered items in the door's port,
     * none in the terminal and none left in the racks. Both censuses are taken after every interruption.
     * <p>
     * What it cannot show is a door row that turned grey: the door stands in a chunk next to the controller's, so the
     * two always unload together, and a reloaded controller starts with no memory of its doors. That rule is the pure
     * {@code core.port.DoorRows} and is pinned by {@code DoorRowsTest}.
     */
    private void doorOrder(VisualScript script) {
        script.server("robustness: store goods for the door order",
                        (server, context) -> refill(server, context, doorFill()))
                .serverUntil("robustness: wait until the door goods are stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the door order",
                        (server, context) -> census(server, "the goods for the door order were stored"))
                .server("robustness: order the goods to the package door at the terminal and walk away",
                        this::startDoorOrder)
                .serverUntil("robustness: wait until the crane carries goods to the door", this::craneCarriesToTheDoor,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: remember dock and controller and move the camera far away", (server, context) -> {
                    doorDeliveredBefore = requireDoorOrderOpen(server, context, "before the camera left").delivered();
                    dockBeforeUnload = crane(server, context);
                    controllerBeforeUnload = controller(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the door order really unload",
                        this::doorOrderUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the door order was read from the save again", (server, context) -> {
                    if (controller(server, context) == controllerBeforeUnload)
                        throw new VisualTestException("the controller block entity was never unloaded and read again");
                    assertDoorOrderCameBack(server, context, "the chunk round trip");
                })
                .server("robustness: census after the chunk round trip during the door order",
                        (server, context) -> census(server, "chunk unload and reload while an order to a door ran"))
                .serverUntil("robustness: wait until the crane carries a later trip to the door",
                        this::craneCarriesLaterDoorTrip, JOB_TIMEOUT_TICKS)
                .server("robustness: save the world in the middle of the door order", (server, context) -> {
                    doorDeliveredBefore = requireDoorTripsLeft(server, context);
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the door order came back after the rejoin",
                        (server, context) -> assertDoorOrderCameBack(server, context, "the save, quit and rejoin"))
                .server("robustness: census after save, quit and rejoin during the door order",
                        (server, context) -> census(server, "save, quit and rejoin while an order to a door ran"))
                .serverUntil("robustness: wait until the door order finished", this::doorOrderDone, JOB_TIMEOUT_TICKS)
                .server("robustness: the door holds exactly what was ordered", this::assertDoorDelivered)
                .server("robustness: census after the door order finished",
                        (server, context) -> census(server, "the order to a door finished after both interruptions"));
    }

    /**
     * <b>A crafter feeder order survives a chunk unload and a save, quit and rejoin</b> (issue #34, ADR-067).
     * <p>
     * The feeder's saved state is the order it serves, the layout, the runs not laid yet and the Crafter slots it
     * locked; the station keeps how many runs of the order were laid, the controller the order with its deadline, and
     * the vanilla Crafter its grid and its disabled slots. They live in four block entities, so only a real chunk unload
     * and a real world reload prove that they come back together. The phase stores coal and sticks, writes the torch
     * pattern and orders {@value #FEEDER_RUNS} runs of torches to the terminal; once the whole order lies in the Crafter
     * as one batch it flies the camera away until the dock and the feeder have really been unloaded, comes back and
     * requires a <b>new</b> feeder serving the same order with the batch still in the grid and the seven unused slots
     * still locked; then it saves while a batch still lies there, quits, rejoins and requires the same. Then the feeder
     * is sped up, and the order must complete with the torches in the terminal, all nine Crafter slots enabled again and
     * the census exactly {@value #FEEDER_RUNS} torch crafts away from where it was. Every census in the phase is on the
     * craft ledger ({@link #feederCensus}).
     */
    private void feederOrder(VisualScript script) {
        script.server("robustness: store coal and sticks for the crafter feeder",
                        (server, context) -> refill(server, context, feederFill()))
                .serverUntil("robustness: wait until the coal and sticks are stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the feeder order",
                        (server, context) -> census(server, "the coal and sticks for the feeder order were stored"))
                .server("robustness: write the torch pattern and order torches through the crafter feeder",
                        this::startFeederOrder)
                .serverUntil("robustness: wait until the feeder laid the whole order into the Crafter",
                        this::feederLaid, JOB_TIMEOUT_TICKS)
                .server("robustness: remember dock and feeder and move the camera far away", (server, context) -> {
                    requireFeederBatch(server, context, "before the camera left");
                    dockBeforeUnload = crane(server, context);
                    feederBeforeUnload = feeder(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the feeder really unload",
                        this::feederUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the feeder was read from the save again", (server, context) -> {
                    if (feeder(server, context) == feederBeforeUnload)
                        throw new VisualTestException("the feeder block entity was never unloaded and read again");
                    requireFeederBatch(server, context, "after the chunk round trip");
                })
                .server("robustness: census after the chunk round trip during the feeder order",
                        (server, context) -> feederCensus(server, "chunk unload and reload while a batch lay in the "
                                + "Crafter"))
                .server("robustness: save the world while a batch lies in the Crafter", (server, context) -> {
                    requireFeederBatch(server, context, "before the save");
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the feeder order came back after the rejoin",
                        (server, context) -> requireFeederBatch(server, context, "after the save, quit and rejoin"))
                .server("robustness: census after save, quit and rejoin during the feeder order",
                        (server, context) -> feederCensus(server, "save, quit and rejoin while a batch lay in the "
                                + "Crafter"))
                .server("robustness: speed the feeder up for the runs that are left",
                        (server, context) -> feederMotor(server.overworld(), context.origin()).generatedSpeed
                                .setValue(FEEDER_FAST_RPM))
                .serverUntil("robustness: wait until the feeder order finished", this::feederOrderDone,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: the feeder order completed and the Crafter has its slots back",
                        this::assertFeederDone);
    }

    /**
     * With chunk loading switched on (M19, issue #10), a job that is running when the player leaves <b>finishes while
     * nobody is anywhere near the aisle</b>, and afterwards the idle aisle lets its chunks go again.
     * <p>
     * This is the exact inverse of {@link #chunkRoundTrip} and the only proof the feature can have. No GameTest can show
     * it: a GameTest area is force-loaded by vanilla itself, so there a held chunk and an ordinary one look alike. The
     * assertion is on the dock's block entity <b>identity</b> for the same reason {@link #dockUnloaded} is —
     * {@code isLoaded} can flip while the object is still the same, and here it must not flip at all.
     * <p>
     * The release half then waits for the opposite: once the aisle is idle it lets go, and only then does the dock really
     * become removed. A count of 0 in the mod's own record would not have proved that the chunk was free again.
     */
    private void chunkHold(VisualScript script) {
        script.server("robustness: switch chunk loading on", (server, context) -> setChunkLoading(HOLD_AISLES))
                .server("robustness: refill the input", (server, context) -> refill(server, context, chunkHoldFill()))
                .serverUntil("robustness: wait until the crane carries items", this::craneCarries, JOB_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until the aisle holds its chunks", this::aisleHoldsChunks,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: remember the dock block entity and move the camera far away", (server, context) -> {
                    dockBeforeUnload = crane(server, context);
                    holdAwaySince = server.overworld().getGameTime();
                    holdJobDone = false;
                    holdOutlastedUnload = false;
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the job finished with nobody near the aisle, the dock checked on "
                        + "every tick", this::holdWatch, UNLOADED_TICKS + JOB_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until the idle aisle lets its chunks go", this::aisleReleasedChunks,
                        HOLD_RELEASE_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until the dock really unloads after the release", this::dockUnloaded,
                        UNLOAD_TIMEOUT_TICKS)
                .server("robustness: switch chunk loading off again and come back", (server, context) -> {
                    setChunkLoading(0);
                    moveToBuildSite(server, context);
                })
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: census after the chunk hold phase",
                        (server, context) -> census(server, "the aisle held and released its own chunks"));
    }

    /**
     * A <b>full rack bay is broken while the crane carries items</b> (M28, issue #20): the one item-conservation event
     * this mod can cause that moves a whole storage location's contents at once, and the one no GameTest can watch
     * across a real job.
     * <p>
     * The bay stands at the far end of the aisle holding two stacks, so breaking it has to produce a pallet carrying
     * more than one {@code ItemStack} could. The census is taken twice: right after the break, while the crane is
     * still carrying and its target may have just vanished under it, and again once the job has finished and the
     * leftovers have been rerouted somewhere else.
     * <p>
     * <b>This step is only meaningful because {@link SceneItemCensus} was taught about pallets in the same commit as
     * the entity.</b> Before that it swept inventories, station buffers, handling heads, item entities and Create
     * packages — and a pallet is none of those, so this very step would have reported PASS while 128 diamonds
     * disappeared.
     * <p>
     * It runs <b>first</b>, so the pallet it leaves is on the floor for the chunk round trip, the save-quit-rejoin and
     * the chunk hold that follow, and is counted by every census after it. That is what proves "a pallet persists
     * across a save, a reload and a chunk unload" with a real unload and a real world reload. The phase therefore ends
     * by starting another job: the one the setup handed it has been used up here, and
     * {@link #chunkRoundTrip(VisualScript)} is about a job that is <b>running</b> when its chunks go.
     */
    private void brokenBay(VisualScript script) {
        script.server("robustness: refill the input with the bay's own item",
                        (server, context) -> refill(server, context, bayFill()))
                .serverUntil("robustness: wait until the crane carries items", this::craneCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: break the full rack bay while the crane carries items", this::breakBay)
                .waitTicks(DROP_SETTLE_TICKS)
                .server("robustness: census after the full bay was broken mid job",
                        (server, context) -> census(server, "a full rack bay broken while the crane carried items"))
                .serverUntil("robustness: wait until the crane finished without that bay", this::craneIdleAndEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after the job finished without the broken bay",
                        (server, context) -> census(server, "the job that lost its bay finished"))
                .server("robustness: start another job for the chunk round trip",
                        (server, context) -> refill(server, context, bayTailFill()))
                .serverUntil("robustness: wait until the crane carries items again", this::craneCarries,
                        JOB_TIMEOUT_TICKS);
    }

    // --- fluid supply in flight (issue #55, ADR-089) -----------------------------------------------------------------

    /** The product of the fluid pattern: an item no other phase moves. */
    private static final ItemKey FLUID_PRODUCT = ItemKey.of(Items.OBSIDIAN);
    /** The pattern slot of the fluid pattern. */
    private static final int FLUID_PATTERN_SLOT = 0;
    /**
     * The station of the fluid phase, above the input: a station without a feeder, because a Crafter Feeder refuses a
     * pattern with a fluid cell and the warehouse then never offers it. It is placed for the phase and broken again.
     */
    private static final RackPosition FLUID_STATION = RackPosition.of(0, 1, Side.RIGHT);

    /** The production order of the fluid phase. */
    private volatile UUID fluidOrder;

    /**
     * <b>A filled bucket on its way to a production station survives a chunk round trip and a save, quit and rejoin</b>
     * (issue #55, ADR-089). The feeder's station gets a pattern with one fluid cell (1000 mB of lava, no item), the bay
     * is given the lava and one empty bucket is stored. The terminal orders the product: the controller plans a fluid
     * line, the crane fills the bucket at the bay and carries it to the station, and once it carries the <b>filled</b>
     * bucket the motor stops. The aisle is unloaded and loaded again, then the world is saved, left and joined again:
     * each time the crane must still carry the same filled bucket for the same supply line, and both censuses must hold.
     * With the motor on again the bucket arrives in the station's buffer, the player's machine takes it out and returns
     * the product and the empty bucket through the input, and the order completes. The phase then clears the pattern
     * and breaks its station, so the phases after it see the warehouse they always saw (a cancelled order would leave a
     * package mode drain allowance for its product and its bucket behind).
     */
    private void fluidSupplyInFlight(VisualScript script) {
        script.server("robustness: place the production station of the fluid phase", (server, context) -> {
                    extraStations = 1;
                    BranchLayout layout = layout(context.origin());
                    server.overworld().setBlockAndUpdate(layout.rackPos(FLUID_STATION),
                            WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState().setValue(
                                    WarehouseProductionBlock.FACING,
                                    layout.sideDirection(FLUID_STATION.side()).getOpposite()));
                })
                .serverUntil("robustness: wait until the controller knows the second station",
                        (server, context) -> controller(server, context).productionStations().size() == 2
                                && !controller(server, context).isMembershipDirty()
                                && controller(server, context).status() == ControllerStatus.READY, JOB_TIMEOUT_TICKS)
                .server("robustness: give the bay lava and store one empty bucket for the fluid supply", (server, context) -> {
                    census(server, "before the fluid supply phase");
                    FluidBayBlockEntity bay = fluidBay(server, context);
                    if (bay.fill(BAY_FLUID.toStack(FluidType.BUCKET_VOLUME), false) != FluidType.BUCKET_VOLUME)
                        throw new VisualTestException("the fluid bay refused the lava of the fluid supply phase");
                    expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, FluidType.BUCKET_VOLUME);
                    refill(server, context, List.of(EMPTY_BUCKET.toStack(1)));
                })
                .serverUntil("robustness: wait until the empty bucket is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census before the fluid order",
                        (server, context) -> census(server, "lava in the bay and an empty bucket in stock"))
                .server("robustness: write the fluid pattern and order its product", this::startFluidOrder)
                .serverUntil("robustness: wait until the crane carries the filled bucket to the station, then stop "
                        + "the motor", (server, context) -> stopWhenCarryingForFill(server, context, FILLED_BUCKET),
                        JOB_TIMEOUT_TICKS)
                .server("robustness: the bay filled the bucket; move the camera far away", (server, context) -> {
                    expected = SceneItemCensus.filled(expected, EMPTY_BUCKET, FILLED_BUCKET, 1);
                    census(server, "the bay filled the bucket of the fluid supply");
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the fluid supply really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the fluid supply trip was read from the save again", (server, context) -> {
                    assertDockWasReloaded(server, context);
                    requireFluidTrip(server, context, "after the chunk round trip");
                })
                .server("robustness: census after the chunk round trip during the fluid supply",
                        (server, context) -> census(server, "chunk unload and reload while a filled bucket was on its "
                                + "way to a station"))
                .server("robustness: save the world while the filled bucket is on its way to the station",
                        (server, context) -> {
                            requireFluidTrip(server, context, "before the save");
                            server.saveEverything(true, true, true);
                        });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the fluid supply trip came back after the rejoin",
                        (server, context) -> requireFluidTrip(server, context, "after save, quit and rejoin"))
                .server("robustness: census after save, quit and rejoin during the fluid supply",
                        (server, context) -> census(server, "save, quit and rejoin while a filled bucket was on its "
                                + "way to a station"))
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the filled bucket lies in the station's buffer",
                        (server, context) -> fluidStation(server, context).bufferedItems().count(FILLED_BUCKET) == 1
                                && craneIdleAndEmpty(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: census with the bucket in the station", (server, context) -> {
                    census(server, "the filled bucket arrived in the station's buffer");
                    LOGGER.info(PREFIX + "robustness: PASS the filled bucket reached the station after a chunk round "
                            + "trip and a rejoin, census {}, fluid {} mB", SceneItemCensus.describe(expected),
                            SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: the player's machine takes the bucket, makes the product and returns the empty "
                        + "bucket", this::machineWorksOnTheBucket)
                .serverUntil("robustness: wait until the order is complete and the product is in the terminal",
                        (server, context) -> controller(server, context).productionOrders().stream().anyMatch(
                                order -> order.id().equals(fluidOrder) && order.state() == ProductionOrderState.COMPLETE)
                                && terminal(server, context).bufferedItems().count(FLUID_PRODUCT) == 1
                                && craneIdleAndInputEmpty(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: the player takes the product out and the pattern goes",
                        this::takeFluidProductAndClear)
                .server("robustness: census after the fluid supply phase",
                        (server, context) -> census(server, "the fluid supply phase ended and the pattern is gone"))
                .server("robustness: break the station of the fluid phase", (server, context) -> {
                    extraStations = 0;
                    server.overworld().setBlockAndUpdate(layout(context.origin()).rackPos(FLUID_STATION),
                            Blocks.AIR.defaultBlockState());
                })
                .serverUntil("robustness: wait until the controller forgot the second station",
                        (server, context) -> controller(server, context).productionStations().size() == 1
                                && !controller(server, context).isMembershipDirty()
                                && controller(server, context).status() == ControllerStatus.READY, JOB_TIMEOUT_TICKS)
                .server("robustness: census with the warehouse as before",
                        (server, context) -> census(server, "the station of the fluid phase is gone again"));
    }

    private void startFluidOrder(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = fluidStation(server, context);
        if (station.editFluidCell(FLUID_PATTERN_SLOT, 0, "minecraft:lava", FluidType.BUCKET_VOLUME)
                != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || !station.setPatternEntry(FLUID_PATTERN_SLOT, ProductionPatterns.RESULT_ENTRY, FLUID_PRODUCT, 1))
            throw new VisualTestException("the fluid pattern could not be written into the station");
        RequestResult result = controller(server, context).request(terminal(server, context).getBlockPos(),
                FLUID_PRODUCT, 1);
        if (!result.isAccepted() || result.producing() != 1)
            throw new VisualTestException("the fluid order was not produced in full: " + result);
        fluidOrder = controller(server, context).productionOrders().stream()
                .filter(order -> order.isOpen() && order.result().equals(FLUID_PRODUCT)).map(ProductionOrder::id)
                .findFirst().orElseThrow(() -> new VisualTestException("no production order for the fluid product"));
        LOGGER.info(PREFIX + "robustness: ordered one {} through a fluid cell of lava (order {})", FLUID_PRODUCT,
                fluidOrder);
    }

    /** The crane carries the filled bucket of this order's fluid line, and the order is still open. */
    private void requireFluidTrip(MinecraftServer server, VisualContext context, String when) {
        if (!carriesForFill(server, context, FILLED_BUCKET))
            throw new VisualTestException(when + " the crane does not carry the filled bucket of the fluid supply: "
                    + crane(server, context).currentJob());
        if (controller(server, context).productionOrders().stream().noneMatch(
                order -> order.id().equals(fluidOrder) && order.isOpen()))
            throw new VisualTestException(when + " the fluid order is gone: "
                    + controller(server, context).productionOrders());
    }

    /**
     * The player's machine: the filled bucket leaves the station through its extract-only handler (the lava goes with
     * it, out of the census), and what the machine made and the empty bucket come back through the warehouse input, which
     * is what completes the order.
     */
    private void machineWorksOnTheBucket(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = fluidStation(server, context);
        IItemHandler buffer = station.externalHandler();
        int taken = 0;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            if (FILLED_BUCKET.matches(buffer.getStackInSlot(slot)))
                taken += buffer.extractItem(slot, 1, false).getCount();
        }
        if (taken != 1)
            throw new VisualTestException("the station held " + taken + " filled buckets, not one");
        expected = SceneItemCensus.plus(expected, FILLED_BUCKET, -1);
        expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, -FluidType.BUCKET_VOLUME);
        census(server, "the player's machine took the lava bucket out of the station");
        refill(server, context, List.of(FLUID_PRODUCT.toStack(1), EMPTY_BUCKET.toStack(1)));
    }

    private void takeFluidProductAndClear(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        IItemHandler buffer = terminal.externalHandler();
        int taken = 0;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            if (FLUID_PRODUCT.matches(buffer.getStackInSlot(slot)))
                taken += buffer.extractItem(slot, 1, false).getCount();
        }
        if (taken != 1)
            throw new VisualTestException("the terminal held " + taken + " of the fluid product, not one");
        expected = SceneItemCensus.plus(expected, FLUID_PRODUCT, -1);
        WarehouseProductionBlockEntity station = fluidStation(server, context);
        station.editFluidCell(FLUID_PATTERN_SLOT, 0, null, 0);
        station.setPatternEntry(FLUID_PATTERN_SLOT, ProductionPatterns.RESULT_ENTRY, FLUID_PRODUCT, 0);
        census(server, "the player took the product of the fluid pattern out of the terminal");
    }

    private static WarehouseProductionBlockEntity fluidStation(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(FLUID_STATION);
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION
                .getNullable(server.overworld(), pos);
        if (station == null)
            throw new VisualTestException("the production station of the fluid phase at " + pos + " is gone");
        return station;
    }

    // --- tank in flight (issue #70, ADR-093) -------------------------------------------------------------------------

    /** The lava the tank phase's pattern asks for, in millibuckets. */
    private static final int TANK_PHASE_MB = FluidType.BUCKET_VOLUME;

    /** The production order of the tank phase. */
    private volatile UUID tankOrder;
    /** The pour job the crane carried when the motor stopped; the interruptions must give back exactly this one. */
    private volatile UUID tankJob;

    private static ItemKey tankItemKey() {
        return ItemKey.of(WareworksItems.CRANE_FLUID_TANK.get());
    }

    /**
     * <b>Lava in the crane's own tank on its way to a production station survives a chunk round trip and a save, quit
     * and rejoin</b> (issue #70, ADR-093). Crane 1 gets a Crane Fluid Tank, a station on the fluid phase's rack position
     * gets the same pattern (1000 mB of lava, result obsidian), and the terminal orders the product: with a tank crane
     * the controller plans a tank line, the crane pumps the lava at the bay into its tank and carries it to the station.
     * Once the tank holds all of it the motor stops; the aisle is unloaded and loaded again, then the world is saved,
     * left and joined again: each time the crane must still carry the same millibuckets on the same pour job, and both
     * censuses must hold (the fluid census reads the crane's tank). With the motor on again the crane pours into the
     * station's compartment; the player's machine drains it through a real face (the back) and returns the product
     * through the input, the order completes, the station is broken again and the tank taken out empty.
     */
    private void tankInFlight(VisualScript script) {
        script.server("robustness: fit a Crane Fluid Tank to the crane", (server, context) -> {
                    census(server, "before the tank phase");
                    StackerCraneBlockEntity crane = crane(server, context);
                    if (crane.hasTank())
                        throw new VisualTestException("the crane already has a tank before the tank phase");
                    crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    if (!crane.hasTank() || !crane.tank().isEmpty())
                        throw new VisualTestException("the tank was not fitted empty: " + crane.tank().millibuckets());
                    expected = SceneItemCensus.plus(expected, tankItemKey(), 1);
                    extraStations = 1;
                    BranchLayout layout = layout(context.origin());
                    server.overworld().setBlockAndUpdate(layout.rackPos(FLUID_STATION),
                            WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState().setValue(
                                    WarehouseProductionBlock.FACING,
                                    layout.sideDirection(FLUID_STATION.side()).getOpposite()));
                })
                .serverUntil("robustness: wait until the controller knows the station of the tank phase",
                        (server, context) -> controller(server, context).productionStations().size() == 2
                                && !controller(server, context).isMembershipDirty()
                                && controller(server, context).status() == ControllerStatus.READY, JOB_TIMEOUT_TICKS)
                .server("robustness: give the bay lava for the tank", (server, context) -> {
                    FluidBayBlockEntity bay = fluidBay(server, context);
                    if (bay.fill(BAY_FLUID.toStack(TANK_PHASE_MB), false) != TANK_PHASE_MB)
                        throw new VisualTestException("the fluid bay refused the lava of the tank phase");
                    expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, TANK_PHASE_MB);
                    census(server, "the tank is fitted and the bay has the lava");
                })
                .server("robustness: write the fluid pattern and order its product by tank", this::startTankOrder)
                .serverUntil("robustness: wait until the crane's tank holds the lava, then stop the motor",
                        this::stopWhenTankCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: the crane pumped the lava; move the camera far away", (server, context) -> {
                    census(server, "the crane pumped the lava into its tank");
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the tank trip really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the tank trip was read from the save again", (server, context) -> {
                    assertDockWasReloaded(server, context);
                    requireTankTrip(server, context, "after the chunk round trip");
                })
                .server("robustness: census after the chunk round trip during the tank trip",
                        (server, context) -> census(server, "chunk unload and reload while lava in the crane's tank "
                                + "was on its way to a station"))
                .server("robustness: save the world while the lava is in the crane's tank", (server, context) -> {
                    requireTankTrip(server, context, "before the save");
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the tank trip came back after the rejoin",
                        (server, context) -> requireTankTrip(server, context, "after save, quit and rejoin"))
                .server("robustness: census after save, quit and rejoin during the tank trip",
                        (server, context) -> census(server, "save, quit and rejoin while lava in the crane's tank was "
                                + "on its way to a station"))
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the lava is in the station's tank",
                        (server, context) -> fluidStation(server, context).tank().amountOf(BAY_FLUID) == TANK_PHASE_MB
                                && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context),
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census with the lava in the station", (server, context) -> {
                    census(server, "the crane poured the lava into the station's tank");
                    LOGGER.info(PREFIX + "robustness: PASS the crane's tank poured {} mB of lava into the station after "
                            + "a chunk round trip and a rejoin, census {}, fluid {} mB", TANK_PHASE_MB,
                            SceneItemCensus.describe(expected), SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: the player's machine drains the station and returns the product",
                        this::machineDrainsTheStation)
                .serverUntil("robustness: wait until the tank order is complete and the product is in the terminal",
                        (server, context) -> controller(server, context).productionOrders().stream().anyMatch(
                                order -> order.id().equals(tankOrder) && order.state() == ProductionOrderState.COMPLETE)
                                && terminal(server, context).bufferedItems().count(FLUID_PRODUCT) == 1
                                && craneIdleAndInputEmpty(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: the player takes the product out and the pattern goes",
                        this::takeFluidProductAndClear)
                .server("robustness: break the station of the tank phase", (server, context) -> {
                    extraStations = 0;
                    server.overworld().setBlockAndUpdate(layout(context.origin()).rackPos(FLUID_STATION),
                            Blocks.AIR.defaultBlockState());
                })
                .serverUntil("robustness: wait until the controller forgot the station of the tank phase",
                        (server, context) -> controller(server, context).productionStations().size() == 1
                                && !controller(server, context).isMembershipDirty()
                                && controller(server, context).status() == ControllerStatus.READY, JOB_TIMEOUT_TICKS)
                .server("robustness: take the tank out of the crane empty", (server, context) -> {
                    StackerCraneBlockEntity crane = crane(server, context);
                    ItemStack taken = crane.fluidTankItemWithContent();
                    if (taken.isEmpty() || !crane.tank().isEmpty() || CraneFluidTankItem.content(taken).isPresent())
                        throw new VisualTestException("the crane's tank is not empty at the end of the tank phase: "
                                + crane.tank().millibuckets() + " mB of " + crane.tank().fluid());
                    crane.setFluidTankItem(ItemStack.EMPTY);
                    expected = SceneItemCensus.plus(expected, tankItemKey(), -1);
                    census(server, "the tank phase ended, its station and the empty tank are gone");
                });
    }

    private void startTankOrder(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = fluidStation(server, context);
        if (station.editFluidCell(FLUID_PATTERN_SLOT, 0, "minecraft:lava", TANK_PHASE_MB)
                != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || !station.setPatternEntry(FLUID_PATTERN_SLOT, ProductionPatterns.RESULT_ENTRY, FLUID_PRODUCT, 1))
            throw new VisualTestException("the fluid pattern of the tank phase could not be written into the station");
        RequestResult result = controller(server, context).request(terminal(server, context).getBlockPos(),
                FLUID_PRODUCT, 1);
        if (!result.isAccepted() || result.producing() != 1)
            throw new VisualTestException("the tank order was not produced in full: " + result);
        ProductionOrder<ItemKey, ?> order = controller(server, context).productionOrders().stream()
                .filter(open -> open.isOpen() && open.result().equals(FLUID_PRODUCT)).findFirst()
                .orElseThrow(() -> new VisualTestException("no production order for the tank phase's product"));
        List<SupplyLine<ItemKey>> fluidLines = order.lines().stream().filter(SupplyLine::isFluid).toList();
        if (fluidLines.size() != 1 || !fluidLines.getFirst().isTank())
            throw new VisualTestException("the tank phase's order does not have one tank line: " + order.lines());
        tankOrder = order.id();
        LOGGER.info(PREFIX + "robustness: ordered one {} through a tank line of {} mB of lava (order {})",
                FLUID_PRODUCT, TANK_PHASE_MB, tankOrder);
    }

    /** Whether the crane carries the whole lava of the tank line in its tank, on a picked pour job. */
    private boolean tankCarries(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.currentJob().filter(job -> job.type() == JobType.POUR && job.picked()).isPresent()
                && crane.tank().millibuckets() == TANK_PHASE_MB
                && crane.tank().fluid().equals(Optional.of(BAY_FLUID)) && crane.heldItems().isEmpty();
    }

    /** {@link #tankCarries}, and when it holds, the motor stops in the same tick (see {@link #stopWhenCarryingForFill}). */
    private boolean stopWhenTankCarries(MinecraftServer server, VisualContext context) {
        if (!tankCarries(server, context))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        StackerCraneBlockEntity crane = crane(server, context);
        tankJob = crane.currentJob().orElseThrow().id();
        LOGGER.info(PREFIX + "robustness: the crane's tank holds {} mB of lava on pour job {} ({}); the motor stops",
                crane.tank().millibuckets(), tankJob, crane.craneState().phase());
        return true;
    }

    /** The crane carries the same millibuckets on the same pour job, and the tank order is still open. */
    private void requireTankTrip(MinecraftServer server, VisualContext context, String when) {
        StackerCraneBlockEntity crane = crane(server, context);
        if (!tankCarries(server, context)
                || !crane.currentJob().map(job -> job.id().equals(tankJob)).orElse(false))
            throw new VisualTestException(when + " the crane does not carry " + TANK_PHASE_MB + " mB of lava on pour "
                    + "job " + tankJob + ": " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid()
                    + ", job " + crane.currentJob());
        if (controller(server, context).productionOrders().stream().noneMatch(
                order -> order.id().equals(tankOrder) && order.isOpen()))
            throw new VisualTestException(when + " the tank order is gone: "
                    + controller(server, context).productionOrders());
        LOGGER.info(PREFIX + "robustness: PASS {} the crane carries {} mB of lava on pour job {}", when,
                TANK_PHASE_MB, tankJob);
    }

    /**
     * The player's machine: a pipe at the station's back drains the compartment through the station's real fluid
     * capability (the lava leaves the census), and the product comes back through the warehouse input, which completes
     * the order. No bucket is involved on this route.
     */
    private void machineDrainsTheStation(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = fluidStation(server, context);
        Direction back = station.facing().getOpposite();
        IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK,
                station.getBlockPos(), back);
        if (face == null)
            throw new VisualTestException("the station offers no fluid handler at its back (" + back + ")");
        FluidStack drained = face.drain(TANK_PHASE_MB, IFluidHandler.FluidAction.EXECUTE);
        if (drained.getAmount() != TANK_PHASE_MB || !BAY_FLUID.matches(drained) || !station.tank().isEmpty())
            throw new VisualTestException("the station's back gave " + drained.getAmount() + " mB of "
                    + drained.getFluid() + ", tank empty " + station.tank().isEmpty());
        expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, -TANK_PHASE_MB);
        census(server, "the player's machine drained the lava out of the station's back");
        refill(server, context, List.of(FLUID_PRODUCT.toStack(1)));
    }

    // --- fluid in and out in flight (issue #77, ADR-094) -----------------------------------------------------------

    /** The fluid intake of the phase: a free rack position above the storage row. */
    private static final RackPosition IO_INTAKE = RackPosition.of(2, 1, Side.RIGHT);
    /** The copper bay the intake is emptied into and the output is served from, dedicated to water. */
    private static final RackPosition IO_BAY = RackPosition.of(3, 1, Side.RIGHT);
    /** The fluid output of the phase; its lever stands on top of it. */
    private static final RackPosition IO_OUTPUT = RackPosition.of(6, 1, Side.RIGHT);
    private static final FluidKey IO_FLUID = FluidKey.of(Fluids.WATER);
    private static final ItemKey IO_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    /** What the harness pipes into the intake: less than its buffer, so one trip takes it all. */
    private static final int IO_INTAKE_MB = 3 * FluidType.BUCKET_VOLUME;
    /** The output's amount per pulse: its default. */
    private static final int IO_PULSE_MB = FluidType.BUCKET_VOLUME;

    /** The collect job the crane carried when the motor stopped. */
    private volatile UUID ioCollectJob;
    /** The first delivery job the crane carried when the motor stopped. */
    private volatile UUID ioDeliverJob;
    /** The output's demand id, which no interruption may change. */
    private volatile UUID ioDemand;
    /** Every delivery job to the phase's output the per-tick watch has seen. */
    private final Set<UUID> ioDeliveries = Collections.synchronizedSet(new HashSet<>());
    private volatile ServerTickWatch ioWatch;
    /** Where the per-tick watch finds the dock (it gets only the server). */
    private volatile BlockPos ioDockPos;

    /**
     * <b>Fluid on its way from a Fluid Intake into a bay and from a bay into a Fluid Output survives a chunk round trip
     * and a save, quit and rejoin, and a pulse the output counted while no crane could serve it is neither lost nor
     * served twice</b> (issue #77, ADR-094). Crane 1 gets a Crane Fluid Tank again; an intake, a copper bay dedicated to
     * water and an output (filter water bucket, the default 1000 mB per pulse, a lever on top) join the aisle. The
     * harness pipes 3000 mB of water into the intake's back face; once the crane holds the {@code TANK_COLLECT} pick the
     * motor stops, the aisle unloads and loads again and the world is saved, left and joined again, each time with the
     * same job and the same millibuckets in the tank and both censuses exact. The trip lands in the bay. A lever pulse
     * then orders 1000 mB; the picked {@code TANK_DELIVER} goes through the same two interruptions and lands in the
     * released tank. With the motor stopped a second pulse is counted ({@code PendingMb} 1000, no job), survives a save,
     * quit and rejoin as it was, and once the motor runs it is served by exactly one more delivery, while a check on
     * every server tick fails on a third. The harness drains the released tank through a real face, both blocks are
     * broken empty (no loss) and the tank comes out of the crane empty. The bay stays as storage.
     */
    private void fluidIoInFlight(VisualScript script) {
        script.server("robustness: fit a Crane Fluid Tank and place a fluid intake, a water bay and a fluid output",
                        (server, context) -> {
                            census(server, "before the fluid intake and output phase");
                            StackerCraneBlockEntity crane = crane(server, context);
                            if (crane.hasTank())
                                throw new VisualTestException("the crane already has a tank before the fluid io phase");
                            crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                            expected = SceneItemCensus.plus(expected, tankItemKey(), 1);
                            ServerLevel level = server.overworld();
                            BranchLayout layout = layout(context.origin());
                            level.setBlockAndUpdate(layout.rackPos(IO_INTAKE), WareworksBlocks.FLUID_INTAKE
                                    .getDefaultState().setValue(FluidIntakeBlock.FACING,
                                            layout.sideDirection(IO_INTAKE.side()).getOpposite()));
                            level.setBlockAndUpdate(layout.rackPos(IO_OUTPUT), WareworksBlocks.FLUID_OUTPUT
                                    .getDefaultState().setValue(FluidOutputBlock.FACING,
                                            layout.sideDirection(IO_OUTPUT.side()).getOpposite()));
                            BlockPos bay = layout.rackPos(IO_BAY);
                            level.setBlockAndUpdate(bay, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                                    .setValue(FluidBayBlock.FACING, layout.sideDirection(IO_BAY.side())));
                            FluidBayBlockEntity bayBe = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, bay);
                            if (bayBe == null || !bayBe.setStoreFilter(IO_BUCKET.toStack(1)))
                                throw new VisualTestException("the water bay at " + bay + " refused its filter");
                            extraStorage = 1;
                            level.setBlockAndUpdate(ioLeverPos(context), Blocks.LEVER.defaultBlockState()
                                    .setValue(LeverBlock.FACE, AttachFace.FLOOR)
                                    .setValue(LeverBlock.FACING, layout.sideDirection(IO_OUTPUT.side()))
                                    .setValue(LeverBlock.POWERED, false));
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            if (!output.filterBehaviour().setFilter(IO_BUCKET.toStack(1))
                                    || !output.filterFluid().equals(Optional.of(IO_FLUID))
                                    || output.amountMb() != IO_PULSE_MB || output.pendingMb() != 0)
                                throw new VisualTestException("the fluid output did not take the water filter: filter "
                                        + output.filterFluid() + ", amount " + output.amountMb() + ", pending "
                                        + output.pendingMb());
                            ioDemand = output.demandId();
                        })
                .serverUntil("robustness: wait until the controller knows the intake, the output and the water bay",
                        (server, context) -> {
                            WarehouseControllerBlockEntity controller = controller(server, context);
                            return controller.fluidInputStations().size() == 1
                                    && controller.fluidOutputStations().size() == 1 && sceneReady(server, context)
                                    && controller.isLiveFluidDemand(ioOutput(server, context).demandId());
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: census with the fluid stations in place", (server, context) -> {
                    ioDemand = ioOutput(server, context).demandId();
                    census(server, "the tank is fitted and the fluid stations are in place");
                })
                .server("robustness: a pipe fills the intake through its back face", this::pipeIntoTheIntake)
                .serverUntil("robustness: wait until the crane's tank holds the intake's water, then stop the motor",
                        this::stopWhenCollectCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: the crane pumped the intake empty; move the camera far away", (server, context) -> {
                    census(server, "the crane pumped the intake's water into its tank");
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the collect trip really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the collect trip was read from the save again", (server, context) -> {
                    assertDockWasReloaded(server, context);
                    requireIoTrip(server, context, JobType.TANK_COLLECT, ioCollectJob, IO_INTAKE_MB,
                            "after the chunk round trip");
                    census(server, "chunk unload and reload while intake water was in the crane's tank");
                })
                .server("robustness: save the world while the intake's water is in the crane's tank",
                        (server, context) -> {
                            requireIoTrip(server, context, JobType.TANK_COLLECT, ioCollectJob, IO_INTAKE_MB,
                                    "before the save");
                            server.saveEverything(true, true, true);
                        });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the collect trip came back after the rejoin", (server, context) -> {
                    requireIoTrip(server, context, JobType.TANK_COLLECT, ioCollectJob, IO_INTAKE_MB,
                            "after save, quit and rejoin");
                    census(server, "save, quit and rejoin while intake water was in the crane's tank");
                })
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the intake's water is in the bay",
                        (server, context) -> ioBay(server, context).millibuckets() == IO_INTAKE_MB
                                && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context),
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census with the intake's water in the bay", (server, context) -> {
                    census(server, "the collect trip landed in the bay");
                    LOGGER.info(PREFIX + "robustness: PASS the crane's tank carried {} mB from the fluid intake into a "
                            + "bay after a chunk round trip and a rejoin, census {}, fluid {} mB", IO_INTAKE_MB,
                            SceneItemCensus.describe(expected), SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: a lever pulse orders 1000 mB at the fluid output",
                        (server, context) -> pulseTheOutput(server, context, IO_PULSE_MB))
                .serverUntil("robustness: wait until the crane's tank holds the delivery, then stop the motor",
                        this::stopWhenDeliverCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: the crane pumped the delivery; move the camera far away", (server, context) -> {
                    census(server, "the crane pumped the output's water into its tank");
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the delivery really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the delivery was read from the save again", (server, context) -> {
                    assertDockWasReloaded(server, context);
                    requireDelivery(server, context, "after the chunk round trip");
                    census(server, "chunk unload and reload while a delivery was in the crane's tank");
                })
                .server("robustness: save the world while the delivery is in the crane's tank", (server, context) -> {
                    requireDelivery(server, context, "before the save");
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the delivery came back after the rejoin", (server, context) -> {
                    requireDelivery(server, context, "after save, quit and rejoin");
                    census(server, "save, quit and rejoin while a delivery was in the crane's tank");
                })
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the delivery is in the output's released tank",
                        (server, context) -> {
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            return output.released().millibuckets() == IO_PULSE_MB && output.pendingMb() == 0
                                    && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context);
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: census with the delivery in the output", (server, context) -> {
                    census(server, "the delivery landed in the output's released tank");
                    LOGGER.info(PREFIX + "robustness: PASS the crane's tank delivered {} mB into the fluid output after "
                            + "a chunk round trip and a rejoin, census {}, fluid {} mB", IO_PULSE_MB,
                            SceneItemCensus.describe(expected), SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: stop the motor, watch every tick for a third delivery, and pulse once more",
                        (server, context) -> {
                            motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
                            ioDeliveries.clear();
                            ioDeliveries.add(ioDeliverJob);
                            ioDockPos = context.origin();
                            ioWatch = ServerTickWatch.start("robustness", this::watchDeliveries);
                            pulseTheOutput(server, context, IO_PULSE_MB);
                            requireWaitingPulse(server, context, "right after the pulse with the motor stopped");
                        })
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: the pulse is still waiting; save the world", (server, context) -> {
                    requireIoWatch().check();
                    requireWaitingPulse(server, context, "before the save");
                    census(server, "a pulse waits while the motor is stopped");
                    requireIoWatch().pause(true);
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: the pulse came back as it was", (server, context) -> {
                    requireIoWatch().pause(false);
                    requireWaitingPulse(server, context, "after save, quit and rejoin");
                    census(server, "save, quit and rejoin while a pulse waited");
                })
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the waiting pulse is served",
                        (server, context) -> {
                            requireIoWatch().check();
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            return output.released().millibuckets() == 2 * IO_PULSE_MB && output.pendingMb() == 0
                                    && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context);
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the waiting pulse was served by exactly one delivery", (server, context) -> {
                    requireIoWatch().check();
                    if (ioDeliveries.size() != 2)
                        throw new VisualTestException("the two pulses were served by " + ioDeliveries.size()
                                + " deliveries, not two: " + ioDeliveries);
                    census(server, "the waiting pulse was served after the rejoin");
                    LOGGER.info(PREFIX + "robustness: PASS a pulse counted while the motor stopped survived a rejoin "
                            + "and was served by exactly one delivery of {} mB", IO_PULSE_MB);
                })
                .server("robustness: the player's pump drains the released tank through the output's back",
                        this::drainTheOutput)
                .server("robustness: break the fluid intake and the fluid output empty", (server, context) -> {
                    requireIoWatch().check();
                    ServerLevel level = server.overworld();
                    BranchLayout layout = layout(context.origin());
                    if (ioIntake(server, context).hasFluid())
                        throw new VisualTestException("the fluid intake is not empty before it is broken");
                    // The lever first, so it never pops off as an item when the output under it goes.
                    level.setBlockAndUpdate(ioLeverPos(context), Blocks.AIR.defaultBlockState());
                    level.destroyBlock(layout.rackPos(IO_INTAKE), false);
                    level.destroyBlock(layout.rackPos(IO_OUTPUT), false);
                })
                .serverUntil("robustness: wait until the controller forgot the fluid stations",
                        (server, context) -> controller(server, context).fluidInputStations().isEmpty()
                                && controller(server, context).fluidOutputStations().isEmpty()
                                && !controller(server, context).isLiveFluidDemand(ioDemand)
                                && sceneReady(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: census with the fluid stations gone (nothing lost)", (server, context) -> {
                    ServerTickWatch watch = requireIoWatch();
                    watch.check();
                    watch.stop();
                    ioWatch = null;
                    census(server, "the empty fluid intake and output were broken");
                })
                .server("robustness: take the tank out of the crane empty", (server, context) -> {
                    StackerCraneBlockEntity crane = crane(server, context);
                    ItemStack taken = crane.fluidTankItemWithContent();
                    if (taken.isEmpty() || !crane.tank().isEmpty() || CraneFluidTankItem.content(taken).isPresent())
                        throw new VisualTestException("the crane's tank is not empty at the end of the fluid io "
                                + "phase: " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid());
                    crane.setFluidTankItem(ItemStack.EMPTY);
                    expected = SceneItemCensus.plus(expected, tankItemKey(), -1);
                    census(server, "the fluid io phase ended, its stations and the empty tank are gone");
                });
    }

    /** A pipe at the intake's back face: the fill-only view a real pipe sees takes all of it. */
    private void pipeIntoTheIntake(MinecraftServer server, VisualContext context) {
        FluidIntakeBlockEntity intake = ioIntake(server, context);
        Direction back = intake.facing().getOpposite();
        IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK, intake.getBlockPos(),
                back);
        if (face == null)
            throw new VisualTestException("the fluid intake offers no fluid handler at its back (" + back + ")");
        int filled = face.fill(IO_FLUID.toStack(IO_INTAKE_MB), IFluidHandler.FluidAction.EXECUTE);
        if (filled != IO_INTAKE_MB || intake.buffer().millibuckets() != IO_INTAKE_MB)
            throw new VisualTestException("the intake's back took " + filled + " of " + IO_INTAKE_MB + " mB");
        expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, IO_INTAKE_MB);
        census(server, "a pipe filled the fluid intake");
    }

    /** One rising and one falling edge of the lever on the output; only the rising one orders. */
    private void pulseTheOutput(MinecraftServer server, VisualContext context, int expectedRise) {
        ServerLevel level = server.overworld();
        BlockPos lever = ioLeverPos(context);
        FluidOutputBlockEntity output = ioOutput(server, context);
        int before = output.pendingMb();
        BlockState state = level.getBlockState(lever);
        if (!(state.getBlock() instanceof LeverBlock leverBlock) || state.getValue(LeverBlock.POWERED))
            throw new VisualTestException("the lever on the fluid output is missing or already on: " + state);
        leverBlock.pull(state, level, lever, null);
        int risen = output.pendingMb() - before;
        BlockState on = level.getBlockState(lever);
        ((LeverBlock) on.getBlock()).pull(on, level, lever, null);
        if (risen != expectedRise || output.pendingMb() != before + expectedRise)
            throw new VisualTestException("the lever pulse added " + risen + " mB to the output's pending demand, not "
                    + expectedRise + " (now " + output.pendingMb() + ")");
        LOGGER.info(PREFIX + "robustness: a lever pulse ordered {} mB at the fluid output (pending {} mB)", risen,
                output.pendingMb());
    }

    /** Whether the crane carries a picked job of {@code type} with {@code mb} of water in its tank and nothing else. */
    private boolean ioCarries(MinecraftServer server, VisualContext context, JobType type, int mb) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.currentJob().filter(job -> job.type() == type && job.picked()).isPresent()
                && crane.tank().millibuckets() == mb && crane.tank().fluid().equals(Optional.of(IO_FLUID))
                && crane.heldItems().isEmpty();
    }

    private boolean stopWhenCollectCarries(MinecraftServer server, VisualContext context) {
        if (!ioCarries(server, context, JobType.TANK_COLLECT, IO_INTAKE_MB))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        StackerCraneBlockEntity crane = crane(server, context);
        ioCollectJob = crane.currentJob().orElseThrow().id();
        if (ioIntake(server, context).hasFluid())
            throw new VisualTestException("the collect left water in the intake");
        LOGGER.info(PREFIX + "robustness: the crane's tank holds {} mB of intake water on collect job {} ({}); the motor "
                + "stops", crane.tank().millibuckets(), ioCollectJob, crane.craneState().phase());
        return true;
    }

    private boolean stopWhenDeliverCarries(MinecraftServer server, VisualContext context) {
        if (!ioCarries(server, context, JobType.TANK_DELIVER, IO_PULSE_MB))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        StackerCraneBlockEntity crane = crane(server, context);
        TransportJob<ItemKey, RackPosition> job = crane.currentJob().orElseThrow();
        if (!job.target().equals(IO_OUTPUT) || !job.requestId().equals(Optional.of(ioDemand)))
            throw new VisualTestException("the delivery is not for the phase's output and demand: " + job);
        ioDeliverJob = job.id();
        LOGGER.info(PREFIX + "robustness: the crane's tank holds {} mB on delivery job {} ({}); the motor stops",
                crane.tank().millibuckets(), ioDeliverJob, crane.craneState().phase());
        return true;
    }

    /** The crane carries the same millibuckets on the same job of {@code type}. */
    private void requireIoTrip(MinecraftServer server, VisualContext context, JobType type, UUID jobId, int mb,
                               String when) {
        StackerCraneBlockEntity crane = crane(server, context);
        if (!ioCarries(server, context, type, mb) || !crane.currentJob().map(job -> job.id().equals(jobId)).orElse(false))
            throw new VisualTestException(when + " the crane does not carry " + mb + " mB of water on " + type + " job "
                    + jobId + ": " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid() + ", job "
                    + crane.currentJob());
        LOGGER.info(PREFIX + "robustness: PASS {} the crane carries {} mB of water on {} job {}", when, mb, type, jobId);
    }

    /** The delivery is the same, and the output still waits for it under the same demand id. */
    private void requireDelivery(MinecraftServer server, VisualContext context, String when) {
        requireIoTrip(server, context, JobType.TANK_DELIVER, ioDeliverJob, IO_PULSE_MB, when);
        FluidOutputBlockEntity output = ioOutput(server, context);
        if (output.pendingMb() != IO_PULSE_MB || !output.demandId().equals(ioDemand) || !output.released().isEmpty())
            throw new VisualTestException(when + " the output does not wait for the delivery: pending "
                    + output.pendingMb() + ", demand " + output.demandId() + " (was " + ioDemand + "), released "
                    + output.released().millibuckets());
    }

    /** A pulse waits: pending 1000, the same demand, no job on the crane and none in flight for the output. */
    private void requireWaitingPulse(MinecraftServer server, VisualContext context, String when) {
        FluidOutputBlockEntity output = ioOutput(server, context);
        StackerCraneBlockEntity crane = crane(server, context);
        long inFlight = controller(server, context).pourLedger().inFlight(ioDemand);
        if (output.pendingMb() != IO_PULSE_MB || !output.demandId().equals(ioDemand)
                || output.released().millibuckets() != IO_PULSE_MB || crane.currentJob().isPresent() || inFlight != 0)
            throw new VisualTestException(when + " the pulse does not wait as it should: pending " + output.pendingMb()
                    + ", demand " + output.demandId() + " (was " + ioDemand + "), released "
                    + output.released().millibuckets() + ", crane job " + crane.currentJob() + ", in flight "
                    + inFlight);
        LOGGER.info(PREFIX + "robustness: PASS {} the output waits with {} mB pending and no delivery job", when,
                output.pendingMb());
    }

    /** On every server tick: records each delivery to the phase's output and fails on a third one. */
    private void watchDeliveries(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos dock = ioDockPos;
        if (dock == null || !level.isLoaded(dock))
            return;
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            return;
        crane.currentJob().filter(job -> job.type() == JobType.TANK_DELIVER && job.target().equals(IO_OUTPUT))
                .ifPresent(job -> {
                    ioDeliveries.add(job.id());
                    if (ioDeliveries.size() > 2)
                        throw new VisualTestException("a third delivery to the fluid output was planned: "
                                + ioDeliveries);
                });
    }

    private ServerTickWatch requireIoWatch() {
        ServerTickWatch running = ioWatch;
        if (running == null)
            throw new VisualTestException("the fluid io phase's per-tick watch is not running");
        return running;
    }

    private static BlockPos ioLeverPos(VisualContext context) {
        return layout(context.origin()).rackPos(IO_OUTPUT).above();
    }

    private static FluidIntakeBlockEntity ioIntake(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(IO_INTAKE);
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(server.overworld(), pos);
        if (intake == null)
            throw new VisualTestException("the fluid intake at " + pos + " is gone");
        return intake;
    }

    private static FluidOutputBlockEntity ioOutput(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(IO_OUTPUT);
        FluidOutputBlockEntity output = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(server.overworld(), pos);
        if (output == null)
            throw new VisualTestException("the fluid output at " + pos + " is gone");
        return output;
    }

    private static FluidBayBlockEntity ioBay(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(IO_BAY);
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(server.overworld(), pos);
        if (bay == null)
            throw new VisualTestException("the water bay at " + pos + " is gone");
        return bay;
    }

    /** The player's pump: the output's back face drains the whole released tank; the water leaves the census. */
    private void drainTheOutput(MinecraftServer server, VisualContext context) {
        requireIoWatch().check();
        FluidOutputBlockEntity output = ioOutput(server, context);
        Direction back = output.facing().getOpposite();
        IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK, output.getBlockPos(),
                back);
        if (face == null)
            throw new VisualTestException("the fluid output offers no fluid handler at its back (" + back + ")");
        int all = 2 * IO_PULSE_MB;
        FluidStack drained = face.drain(all, IFluidHandler.FluidAction.EXECUTE);
        if (drained.getAmount() != all || !IO_FLUID.matches(drained) || !output.released().isEmpty())
            throw new VisualTestException("the output's back gave " + drained.getAmount() + " mB of "
                    + drained.getFluid() + ", released empty " + output.released().isEmpty());
        expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, -all);
        census(server, "the player's pump drained the fluid output's released tank");
    }

    // --- fluid result in flight (issue #82, ADR-096) -----------------------------------------------------------------

    /** The ingredient of the fluid result pattern: one per run. */
    private static final ItemKey FR_INGREDIENT = ItemKey.of(Items.COBBLESTONE);
    /** The fluid the pattern makes: the fluid io phase's water, so its water bay takes it. */
    private static final String FR_FLUID_ID = "minecraft:water";
    /** What one run makes and the order asks for, in millibuckets. */
    private static final int FR_MB = FluidType.BUCKET_VOLUME;

    /** The fluid order of the phase. */
    private volatile UUID frOrder;
    /** The collect job the crane carried when the motor stopped; the interruptions must give back exactly this one. */
    private volatile UUID frCollectJob;
    /** The water in the phase's bay before the order, which the landing may raise by {@link #FR_MB} at most. */
    private volatile int frBayBefore;
    private volatile ServerTickWatch frWatch;
    /** Where the per-tick watch finds the aisle (it gets only the server). */
    private volatile BlockPos frDockPos;

    /**
     * <b>Made fluid on its way from a Fluid Intake into a bay survives a chunk round trip and a save, quit and rejoin,
     * and completes its fluid order exactly once</b> (issue #82, ADR-096). Crane 1 gets its tank again, a Fluid Intake
     * stands on the fluid io phase's rack position again, and a production station on the fluid phase's rack position
     * gets the pattern "1 cobblestone -> 1000 mB water" (a fluid result). One cobblestone is stored and the controller
     * is asked to make 1000 mB of water: the crane brings the cobblestone to the station, the harness (the player's
     * machine) takes it out and pumps 1000 mB of water into the intake through its real back face. Once the crane holds
     * the picked {@code TANK_COLLECT} the motor stops; the aisle unloads and loads again, the world is saved, left and
     * joined again, each time with the same job, the same millibuckets and the order still open with nothing produced,
     * and both censuses exact. With the motor on the collect lands in the water bay and completes the order with 1000 mB
     * produced, while a check on every server tick fails if the order ever counts more than 1000 mB or the bay rises by
     * more. The station and the intake are broken empty and the tank comes out of the crane empty.
     */
    private void fluidResultInFlight(VisualScript script) {
        script.server("robustness: fit the tank, place a fluid intake and a station with a fluid result pattern",
                        (server, context) -> {
                            census(server, "before the fluid result phase");
                            StackerCraneBlockEntity crane = crane(server, context);
                            if (crane.hasTank())
                                throw new VisualTestException("the crane already has a tank before the fluid result "
                                        + "phase");
                            crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                            expected = SceneItemCensus.plus(expected, tankItemKey(), 1);
                            ServerLevel level = server.overworld();
                            BranchLayout layout = layout(context.origin());
                            level.setBlockAndUpdate(layout.rackPos(IO_INTAKE), WareworksBlocks.FLUID_INTAKE
                                    .getDefaultState().setValue(FluidIntakeBlock.FACING,
                                            layout.sideDirection(IO_INTAKE.side()).getOpposite()));
                            extraStations = 1;
                            level.setBlockAndUpdate(layout.rackPos(FLUID_STATION),
                                    WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState().setValue(
                                            WarehouseProductionBlock.FACING,
                                            layout.sideDirection(FLUID_STATION.side()).getOpposite()));
                        })
                .serverUntil("robustness: wait until the controller knows the intake and the station",
                        (server, context) -> controller(server, context).fluidInputStations().size() == 1
                                && sceneReady(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: write the fluid result pattern and store one cobblestone", (server, context) -> {
                    WarehouseProductionBlockEntity station = fluidStation(server, context);
                    if (!station.setPatternEntry(FLUID_PATTERN_SLOT, 0, FR_INGREDIENT, 1)
                            || station.editFluidResult(FLUID_PATTERN_SLOT, Optional.of(new FluidCell(FR_FLUID_ID,
                            FR_MB))) != WarehouseProductionBlockEntity.EditOutcome.CHANGED)
                        throw new VisualTestException("the fluid result pattern could not be written into the station");
                    census(server, "the tank is fitted, the intake and the fluid result station are in place");
                    refill(server, context, List.of(FR_INGREDIENT.toStack(1)));
                })
                .serverUntil("robustness: wait until the cobblestone is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: make 1000 mB of water and watch every tick for a second credit",
                        this::startFluidResultOrder)
                .serverUntil("robustness: wait until the cobblestone lies in the station's buffer",
                        (server, context) -> fluidStation(server, context).bufferedItems().count(FR_INGREDIENT) == 1
                                && craneIdleAndEmpty(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: the player's machine takes the cobblestone out of the station",
                        this::machineTakesTheCobblestone)
                .serverUntil("robustness: wait until the order waits for its result",
                        (server, context) -> fluidResultOrder(server, context).state()
                                == ProductionOrderState.WAITING_FOR_RESULT, JOB_TIMEOUT_TICKS)
                .server("robustness: the machine pumps the made water into the intake through its back face",
                        (server, context) -> {
                            requireFrWatch().check();
                            FluidIntakeBlockEntity intake = ioIntake(server, context);
                            Direction back = intake.facing().getOpposite();
                            IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK,
                                    intake.getBlockPos(), back);
                            if (face == null)
                                throw new VisualTestException("the fluid intake offers no fluid handler at its back ("
                                        + back + ")");
                            int filled = face.fill(IO_FLUID.toStack(FR_MB), IFluidHandler.FluidAction.EXECUTE);
                            if (filled != FR_MB || intake.buffer().millibuckets() != FR_MB)
                                throw new VisualTestException("the intake's back took " + filled + " of " + FR_MB
                                        + " mB");
                            expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, FR_MB);
                            census(server, "the machine pumped the made water into the fluid intake");
                        })
                .serverUntil("robustness: wait until the crane's tank holds the made water, then stop the motor",
                        this::stopWhenMadeWaterCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: the crane pumped the made water; move the camera far away", (server, context) -> {
                    census(server, "the crane pumped the made water into its tank");
                    dockBeforeUnload = crane(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle chunks with the made water really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the made water's collect was read from the save again",
                        (server, context) -> {
                            assertDockWasReloaded(server, context);
                            requireFluidResultTrip(server, context, "after the chunk round trip");
                            census(server, "chunk unload and reload while made water was in the crane's tank");
                        })
                .server("robustness: save the world while the made water is in the crane's tank", (server, context) -> {
                    requireFluidResultTrip(server, context, "before the save");
                    requireFrWatch().pause(true);
                    server.saveEverything(true, true, true);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the made water's collect came back after the rejoin",
                        (server, context) -> {
                            requireFrWatch().pause(false);
                            requireFluidResultTrip(server, context, "after save, quit and rejoin");
                            census(server, "save, quit and rejoin while made water was in the crane's tank");
                        })
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the made water landed and the fluid order is complete",
                        (server, context) -> {
                            requireFrWatch().check();
                            return fluidResultOrder(server, context).state() == ProductionOrderState.COMPLETE
                                    && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context);
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the fluid order was credited once with the made water", (server, context) -> {
                    requireFrWatch().check();
                    ProductionOrder<ItemKey, RackPosition> order = fluidResultOrder(server, context);
                    int bay = ioBay(server, context).millibuckets();
                    if (order.produced() != FR_MB || bay != frBayBefore + FR_MB)
                        throw new VisualTestException("the fluid order counts " + order.produced() + " mB and the bay "
                                + "rose from " + frBayBefore + " to " + bay + " mB, not by " + FR_MB);
                    census(server, "the made water landed in the bay and completed the fluid order");
                    LOGGER.info(PREFIX + "robustness: PASS made water ({} mB) carried from the fluid intake into a bay "
                            + "after a chunk round trip and a rejoin completed its fluid order once, census {}, fluid "
                            + "{} mB", FR_MB, SceneItemCensus.describe(expected), SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: break the station and the fluid intake empty", (server, context) -> {
                    requireFrWatch().check();
                    if (!fluidStation(server, context).bufferedItems().isEmpty())
                        throw new VisualTestException("the fluid result station is not empty before it is broken");
                    if (ioIntake(server, context).hasFluid())
                        throw new VisualTestException("the fluid intake is not empty before it is broken");
                    ServerLevel level = server.overworld();
                    BranchLayout layout = layout(context.origin());
                    extraStations = 0;
                    level.setBlockAndUpdate(layout.rackPos(FLUID_STATION), Blocks.AIR.defaultBlockState());
                    level.destroyBlock(layout.rackPos(IO_INTAKE), false);
                })
                .serverUntil("robustness: wait until the controller forgot the station and the intake",
                        (server, context) -> controller(server, context).fluidInputStations().isEmpty()
                                && sceneReady(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: take the tank out of the crane empty", (server, context) -> {
                    ServerTickWatch watch = requireFrWatch();
                    watch.check();
                    watch.stop();
                    frWatch = null;
                    StackerCraneBlockEntity crane = crane(server, context);
                    ItemStack taken = crane.fluidTankItemWithContent();
                    if (taken.isEmpty() || !crane.tank().isEmpty() || CraneFluidTankItem.content(taken).isPresent())
                        throw new VisualTestException("the crane's tank is not empty at the end of the fluid result "
                                + "phase: " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid());
                    crane.setFluidTankItem(ItemStack.EMPTY);
                    expected = SceneItemCensus.plus(expected, tankItemKey(), -1);
                    census(server, "the fluid result phase ended, its station, its intake and the empty tank are gone");
                });
    }

    private void startFluidResultOrder(MinecraftServer server, VisualContext context) {
        census(server, "one cobblestone stored for the fluid result pattern");
        WarehouseControllerBlockEntity controller = controller(server, context);
        if (controller.productionOrders().stream().anyMatch(ProductionOrder::makesFluid))
            throw new VisualTestException("a fluid order is open before the fluid result phase ordered one");
        long made = controller.makeFluid(IO_FLUID, FR_MB, StockAccess.PLAYER);
        if (made != FR_MB)
            throw new VisualTestException("the controller promised " + made + " of " + FR_MB + " mB of water");
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders().stream()
                .filter(order -> order.isOpen() && order.makesFluid()).toList();
        if (orders.size() != 1 || !orders.getFirst().resultFluid().equals(Optional.of(FR_FLUID_ID))
                || orders.getFirst().resultAmount() != FR_MB)
            throw new VisualTestException("not one water order of " + FR_MB + " mB: " + orders);
        frOrder = orders.getFirst().id();
        frBayBefore = ioBay(server, context).millibuckets();
        frDockPos = context.origin();
        frWatch = ServerTickWatch.start("robustness", this::watchFluidResult);
        LOGGER.info(PREFIX + "robustness: ordered {} mB of water from a fluid result pattern (order {}), bay at {} mB",
                FR_MB, frOrder, frBayBefore);
    }

    /** The player's machine: the cobblestone leaves the station through its extract-only handler, out of the census. */
    private void machineTakesTheCobblestone(MinecraftServer server, VisualContext context) {
        requireFrWatch().check();
        IItemHandler buffer = fluidStation(server, context).externalHandler();
        int taken = 0;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            if (FR_INGREDIENT.matches(buffer.getStackInSlot(slot)))
                taken += buffer.extractItem(slot, 1, false).getCount();
        }
        if (taken != 1)
            throw new VisualTestException("the station held " + taken + " cobblestone, not one");
        expected = SceneItemCensus.plus(expected, FR_INGREDIENT, -1);
        census(server, "the player's machine took the cobblestone out of the station");
    }

    /** Whether the crane carries the made water on a picked collect, and nothing else. */
    private boolean madeWaterCarries(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()).isPresent()
                && crane.tank().millibuckets() == FR_MB && crane.tank().fluid().equals(Optional.of(IO_FLUID))
                && crane.heldItems().isEmpty();
    }

    private boolean stopWhenMadeWaterCarries(MinecraftServer server, VisualContext context) {
        requireFrWatch().check();
        if (!madeWaterCarries(server, context))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        StackerCraneBlockEntity crane = crane(server, context);
        frCollectJob = crane.currentJob().orElseThrow().id();
        if (ioIntake(server, context).hasFluid())
            throw new VisualTestException("the collect left made water in the intake");
        LOGGER.info(PREFIX + "robustness: the crane's tank holds {} mB of made water on collect job {} ({}); the motor "
                + "stops", crane.tank().millibuckets(), frCollectJob, crane.craneState().phase());
        return true;
    }

    /** The same collect with the same millibuckets, and the fluid order open with nothing produced yet. */
    private void requireFluidResultTrip(MinecraftServer server, VisualContext context, String when) {
        requireFrWatch().check();
        StackerCraneBlockEntity crane = crane(server, context);
        if (!madeWaterCarries(server, context)
                || !crane.currentJob().map(job -> job.id().equals(frCollectJob)).orElse(false))
            throw new VisualTestException(when + " the crane does not carry " + FR_MB + " mB of made water on collect "
                    + "job " + frCollectJob + ": " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid()
                    + ", job " + crane.currentJob());
        ProductionOrder<ItemKey, RackPosition> order = fluidResultOrder(server, context);
        if (!order.isOpen() || order.produced() != 0L || !order.resultFluid().equals(Optional.of(FR_FLUID_ID))
                || order.resultAmount() != FR_MB)
            throw new VisualTestException(when + " the fluid order is not open with nothing produced: " + order);
        LOGGER.info(PREFIX + "robustness: PASS {} the crane carries {} mB of made water on collect job {}, the fluid "
                + "order {} is open with 0 mB produced", when, FR_MB, frCollectJob, frOrder);
    }

    private ProductionOrder<ItemKey, RackPosition> fluidResultOrder(MinecraftServer server, VisualContext context) {
        return controller(server, context).productionOrders().stream().filter(order -> order.id().equals(frOrder))
                .findFirst().orElseThrow(() -> new VisualTestException("the fluid order " + frOrder + " is gone: "
                        + controller(server, context).productionOrders()));
    }

    /**
     * On every server tick: the fluid order never counts more than it asked for, nor does the bay rise by more. It reads
     * only chunks that are already loaded ({@code getChunkNow}): {@code getBlockEntity} on a server level adds a one-tick
     * ticket, and a check on every tick would then keep the aisle loaded through the chunk round trip.
     */
    private void watchFluidResult(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos dock = frDockPos;
        if (dock == null)
            return;
        if (loadedBlockEntity(level, dock.relative(AISLE.getOpposite()))
                instanceof WarehouseControllerBlockEntity controller) {
            controller.productionOrders().stream().filter(order -> order.id().equals(frOrder)).findFirst()
                    .filter(order -> order.produced() > FR_MB).ifPresent(order -> {
                        throw new VisualTestException("the fluid order counts " + order.produced() + " mB, more than "
                                + "the " + FR_MB + " it asked for");
                    });
        }
        if (loadedBlockEntity(level, layout(dock).rackPos(IO_BAY)) instanceof FluidBayBlockEntity bay
                && bay.millibuckets() > frBayBefore + FR_MB)
            throw new VisualTestException("the water bay rose to " + bay.millibuckets() + " mB, more than " + FR_MB
                    + " above the " + frBayBefore + " it held");
    }

    /** The block entity at {@code pos} if its chunk is loaded right now, without a ticket that would keep it loaded. */
    private static net.minecraft.world.level.block.entity.BlockEntity loadedBlockEntity(ServerLevel level,
                                                                                         BlockPos pos) {
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource()
                .getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntity(pos);
    }

    private ServerTickWatch requireFrWatch() {
        ServerTickWatch running = frWatch;
        if (running == null)
            throw new VisualTestException("the fluid result phase's per-tick watch is not running");
        return running;
    }

    // --- fluid output make in flight (issue #84, ADR-098) ------------------------------------------------------------

    /** Ticks after the pulse within which the output's water order must exist (the pulse queue runs on the next tick). */
    private static final int FOM_PULSE_TICKS = 2;

    /** The output's demand id, which no interruption may change. */
    private volatile UUID fomDemand;
    /** The production order the pulse started. */
    private volatile UUID fomOrder;
    /** The collect job the crane carried when the motor stopped; the interruptions must give back exactly this one. */
    private volatile UUID fomCollectJob;
    /** The game time of the pulse. */
    private volatile long fomPulseTick;
    /** Pulses at the phase's output so far; the deliveries to it never outnumber them. */
    private volatile int fomPulses;
    /** Every delivery job for the output's demand the per-tick watch has seen. */
    private final Set<UUID> fomDeliveries = Collections.synchronizedSet(new HashSet<>());
    private volatile ServerTickWatch fomWatch;
    /** Where the per-tick watch finds the aisle (it gets only the server). */
    private volatile BlockPos fomDockPos;

    /**
     * <b>A Fluid Output pulse that finds no stock makes its fluid once and is served once, across a chunk round trip and
     * a save, quit and rejoin</b> (issue #84, ADR-098). Crane 1 gets its tank again; a Fluid Intake, the fluid result
     * phase's station with the same pattern "1 cobblestone -> 1000 mB water" and a Fluid Output (filter water bucket,
     * 1000 mB per pulse, "From stock, else make it", a lever on top) join the aisle. The water bay is drained so the
     * warehouse holds no water at all, and one cobblestone is stored. One lever pulse then starts exactly one water
     * order backed by the output's demand id. The harness (the player's machine) takes the cobblestone out of the station
     * and pumps 1000 mB into the intake; once the crane holds the picked {@code TANK_COLLECT} the motor stops, the aisle
     * unloads and loads again, and the world is saved, left and joined again, each time with the same collect, the same
     * order backed by the same demand id, 1000 mB still being made and both censuses exact. With the motor on the
     * collect lands, the order completes with 1000 mB and exactly one {@code TANK_DELIVER} brings the water into the
     * output. A check on every server tick fails on a second open root order for the output, on more deliveries than
     * pulses and on any {@code FILL} job. The output, the station and the intake are broken empty and the tank comes out
     * of the crane empty.
     */
    private void fluidOutputMakeInFlight(VisualScript script) {
        script.server("robustness: fit the tank, place a fluid intake, a fluid result station and a making fluid output",
                        (server, context) -> {
                            census(server, "before the fluid output make phase");
                            StackerCraneBlockEntity crane = crane(server, context);
                            if (crane.hasTank())
                                throw new VisualTestException("the crane already has a tank before the fluid output "
                                        + "make phase");
                            crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                            expected = SceneItemCensus.plus(expected, tankItemKey(), 1);
                            ServerLevel level = server.overworld();
                            BranchLayout layout = layout(context.origin());
                            level.setBlockAndUpdate(layout.rackPos(IO_INTAKE), WareworksBlocks.FLUID_INTAKE
                                    .getDefaultState().setValue(FluidIntakeBlock.FACING,
                                            layout.sideDirection(IO_INTAKE.side()).getOpposite()));
                            extraStations = 1;
                            level.setBlockAndUpdate(layout.rackPos(FLUID_STATION),
                                    WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState().setValue(
                                            WarehouseProductionBlock.FACING,
                                            layout.sideDirection(FLUID_STATION.side()).getOpposite()));
                            level.setBlockAndUpdate(layout.rackPos(IO_OUTPUT), WareworksBlocks.FLUID_OUTPUT
                                    .getDefaultState().setValue(FluidOutputBlock.FACING,
                                            layout.sideDirection(IO_OUTPUT.side()).getOpposite()));
                            level.setBlockAndUpdate(ioLeverPos(context), Blocks.LEVER.defaultBlockState()
                                    .setValue(LeverBlock.FACE, AttachFace.FLOOR)
                                    .setValue(LeverBlock.FACING, layout.sideDirection(IO_OUTPUT.side()))
                                    .setValue(LeverBlock.POWERED, false));
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            if (!output.filterBehaviour().setFilter(IO_BUCKET.toStack(1))
                                    || !output.filterFluid().equals(Optional.of(IO_FLUID))
                                    || output.amountMb() != IO_PULSE_MB || output.pendingMb() != 0
                                    || !output.setMakesFluid(true) || !output.makesFluid())
                                throw new VisualTestException("the fluid output did not take the water filter and the "
                                        + "make option: filter " + output.filterFluid() + ", amount "
                                        + output.amountMb() + ", pending " + output.pendingMb() + ", makes "
                                        + output.makesFluid());
                        })
                .serverUntil("robustness: wait until the controller knows the intake, the station and the output",
                        (server, context) -> {
                            WarehouseControllerBlockEntity controller = controller(server, context);
                            return controller.fluidInputStations().size() == 1
                                    && controller.fluidOutputStations().size() == 1 && sceneReady(server, context)
                                    && controller.isLiveFluidDemand(ioOutput(server, context).demandId());
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: write the fluid result pattern and drain every bay that holds water",
                        (server, context) -> {
                            fomDemand = ioOutput(server, context).demandId();
                            census(server, "the tank is fitted, the intake, the station and the making output are in "
                                    + "place");
                            WarehouseProductionBlockEntity station = fluidStation(server, context);
                            if (!station.setPatternEntry(FLUID_PATTERN_SLOT, 0, FR_INGREDIENT, 1)
                                    || station.editFluidResult(FLUID_PATTERN_SLOT, Optional.of(new FluidCell(
                                    FR_FLUID_ID, FR_MB))) != WarehouseProductionBlockEntity.EditOutcome.CHANGED)
                                throw new VisualTestException("the fluid result pattern could not be written into the "
                                        + "station");
                            drainAllWater(server, context);
                        })
                .serverUntil("robustness: wait until the warehouse counts no water",
                        (server, context) -> controller(server, context).fluidStockIndex().count(IO_FLUID) == 0L,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: the warehouse holds no water at all; store one cobblestone", (server, context) -> {
                    census(server, "every bay was drained of water");
                    long water = expectedFluid.getOrDefault(IO_FLUID, 0L);
                    StackerCraneBlockEntity crane = crane(server, context);
                    FluidOutputBlockEntity output = ioOutput(server, context);
                    if (water != 0L || !crane.tank().isEmpty() || !output.stock().isEmpty()
                            || !output.released().isEmpty())
                        throw new VisualTestException("the warehouse still holds water: census " + water + " mB, crane "
                                + crane.tank().millibuckets() + " mB, output stock " + output.stock().millibuckets()
                                + " mB, released " + output.released().millibuckets() + " mB");
                    LOGGER.info(PREFIX + "robustness: PASS the warehouse holds 0 mB of water before the pulse");
                    refill(server, context, List.of(FR_INGREDIENT.toStack(1)));
                })
                .serverUntil("robustness: wait until the cobblestone is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: watch every tick and pulse the making output once", this::startOutputMake)
                .serverUntil("robustness: wait until the pulse started one water order backed by the output",
                        this::outputMakeStarted, JOB_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until the cobblestone lies in the station's buffer",
                        (server, context) -> {
                            requireFomWatch().check();
                            return fluidStation(server, context).bufferedItems().count(FR_INGREDIENT) == 1
                                    && craneIdleAndEmpty(server, context);
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the player's machine takes the cobblestone out of the station",
                        (server, context) -> {
                            requireFomWatch().check();
                            takeTheCobblestone(server, context);
                        })
                .serverUntil("robustness: wait until the output's order waits for its result",
                        (server, context) -> {
                            requireFomWatch().check();
                            return outputMakeOrder(server, context).state() == ProductionOrderState.WAITING_FOR_RESULT;
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the machine pumps the made water into the intake through its back face",
                        (server, context) -> {
                            requireFomWatch().check();
                            pumpMadeWaterIntoTheIntake(server, context);
                        })
                .serverUntil("robustness: wait until the crane's tank holds the output's made water, then stop the "
                        + "motor", this::stopWhenOutputWaterCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: the crane pumped the output's made water; move the camera far away",
                        (server, context) -> {
                            census(server, "the crane pumped the output's made water into its tank");
                            dockBeforeUnload = crane(server, context);
                            moveAway(server, context);
                        })
                .serverUntil("robustness: wait until the aisle chunks with the output's made water really unload",
                        this::dockUnloaded, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle and the output's demand are back",
                        (server, context) -> sceneLoaded(server, context)
                                && controller(server, context).isLiveFluidDemand(fomDemand), CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the output's collect was read from the save again",
                        (server, context) -> {
                            assertDockWasReloaded(server, context);
                            requireOutputMakeTrip(server, context, "after the chunk round trip");
                            census(server, "chunk unload and reload while the output's made water was in the tank");
                        })
                .server("robustness: save the world while the output's made water is in the crane's tank",
                        (server, context) -> {
                            requireOutputMakeTrip(server, context, "before the save");
                            requireFomWatch().pause(true);
                            server.saveEverything(true, true, true);
                        });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle and the output's demand are back after the reload",
                        (server, context) -> sceneLoaded(server, context)
                                && controller(server, context).isLiveFluidDemand(fomDemand), CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the output's collect came back after the rejoin",
                        (server, context) -> {
                            requireFomWatch().pause(false);
                            requireOutputMakeTrip(server, context, "after save, quit and rejoin");
                            census(server, "save, quit and rejoin while the output's made water was in the tank");
                        })
                .server("robustness: start the motor again", this::powerOn)
                .serverUntil("robustness: wait until the made water landed and the output's order is complete",
                        (server, context) -> {
                            requireFomWatch().check();
                            return outputMakeOrder(server, context).state() == ProductionOrderState.COMPLETE;
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the output's order was credited once with the made water", (server, context) -> {
                    requireFomWatch().check();
                    ProductionOrder<ItemKey, RackPosition> order = outputMakeOrder(server, context);
                    if (order.produced() != FR_MB)
                        throw new VisualTestException("the output's order counts " + order.produced() + " mB, not "
                                + FR_MB);
                    LOGGER.info(PREFIX + "robustness: PASS the output's water order {} completed with {} mB produced",
                            fomOrder, order.produced());
                })
                .serverUntil("robustness: wait until one delivery brought the made water into the output",
                        (server, context) -> {
                            requireFomWatch().check();
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            return output.released().millibuckets() == IO_PULSE_MB && output.pendingMb() == 0
                                    && crane(server, context).tank().isEmpty() && craneIdleAndEmpty(server, context);
                        }, JOB_TIMEOUT_TICKS)
                .server("robustness: the made water was delivered once", (server, context) -> {
                    requireFomWatch().check();
                    FluidOutputBlockEntity output = ioOutput(server, context);
                    WarehouseControllerBlockEntity controller = controller(server, context);
                    if (fomDeliveries.size() != 1 || !output.demandId().equals(fomDemand)
                            || controller.fluidMakingMbFor(fomDemand) != 0L
                            || controller.fluidStockIndex().count(IO_FLUID) != 0L)
                        throw new VisualTestException("the made water was not delivered exactly once: deliveries "
                                + fomDeliveries + ", demand " + output.demandId() + " (was " + fomDemand
                                + "), still making " + controller.fluidMakingMbFor(fomDemand) + " mB, water in the bays "
                                + controller.fluidStockIndex().count(IO_FLUID) + " mB");
                    census(server, "the output's made water was delivered into its released tank");
                })
                .server("robustness: the player's pump drains the output's released tank", (server, context) -> {
                    requireFomWatch().check();
                    FluidOutputBlockEntity output = ioOutput(server, context);
                    Direction back = output.facing().getOpposite();
                    IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK,
                            output.getBlockPos(), back);
                    if (face == null)
                        throw new VisualTestException("the fluid output offers no fluid handler at its back (" + back
                                + ")");
                    FluidStack drained = face.drain(IO_PULSE_MB, IFluidHandler.FluidAction.EXECUTE);
                    if (drained.getAmount() != IO_PULSE_MB || !IO_FLUID.matches(drained)
                            || !output.released().isEmpty())
                        throw new VisualTestException("the output's back gave " + drained.getAmount() + " mB of "
                                + drained.getFluid() + ", released empty " + output.released().isEmpty());
                    expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, -IO_PULSE_MB);
                    census(server, "the player's pump drained the making output's released tank");
                    LOGGER.info(PREFIX + "robustness: PASS fluid output pulse made {} mB of water once and delivered it "
                            + "once after a chunk round trip and a rejoin, census {}, fluid {} mB", FR_MB,
                            SceneItemCensus.describe(expected), SceneFluidCensus.describe(expectedFluid));
                })
                .server("robustness: break the fluid output, the station and the fluid intake empty",
                        (server, context) -> {
                            requireFomWatch().check();
                            if (!fluidStation(server, context).bufferedItems().isEmpty())
                                throw new VisualTestException("the fluid result station is not empty before it is "
                                        + "broken");
                            if (ioIntake(server, context).hasFluid())
                                throw new VisualTestException("the fluid intake is not empty before it is broken");
                            FluidOutputBlockEntity output = ioOutput(server, context);
                            if (output.pendingMb() != 0 || !output.released().isEmpty() || !output.stock().isEmpty())
                                throw new VisualTestException("the fluid output is not empty before it is broken");
                            ServerLevel level = server.overworld();
                            BranchLayout layout = layout(context.origin());
                            // The lever first, so it never pops off as an item when the output under it goes.
                            level.setBlockAndUpdate(ioLeverPos(context), Blocks.AIR.defaultBlockState());
                            level.destroyBlock(layout.rackPos(IO_OUTPUT), false);
                            extraStations = 0;
                            level.setBlockAndUpdate(layout.rackPos(FLUID_STATION), Blocks.AIR.defaultBlockState());
                            level.destroyBlock(layout.rackPos(IO_INTAKE), false);
                        })
                .serverUntil("robustness: wait until the controller forgot the output, the station and the intake",
                        (server, context) -> controller(server, context).fluidInputStations().isEmpty()
                                && controller(server, context).fluidOutputStations().isEmpty()
                                && !controller(server, context).isLiveFluidDemand(fomDemand)
                                && sceneReady(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: take the tank out of the crane empty", (server, context) -> {
                    ServerTickWatch watch = requireFomWatch();
                    watch.check();
                    watch.stop();
                    fomWatch = null;
                    StackerCraneBlockEntity crane = crane(server, context);
                    ItemStack taken = crane.fluidTankItemWithContent();
                    if (taken.isEmpty() || !crane.tank().isEmpty() || CraneFluidTankItem.content(taken).isPresent())
                        throw new VisualTestException("the crane's tank is not empty at the end of the fluid output "
                                + "make phase: " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid());
                    crane.setFluidTankItem(ItemStack.EMPTY);
                    expected = SceneItemCensus.plus(expected, tankItemKey(), -1);
                    census(server, "the fluid output make phase ended, its blocks and the empty tank are gone");
                });
    }

    /**
     * Empties every bay that holds water through its own ungated drain, declared in the fluid census: leftover water from
     * an earlier phase would serve the pulse from stock, and the phase would prove nothing about production.
     */
    private void drainAllWater(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controller(server, context);
        BranchLayout layout = layout(context.origin());
        List<RackPosition> holding = controller.fluidStockIndex().locationsOf(IO_FLUID).stream()
                .map(entry -> entry.location()).toList();
        for (RackPosition rack : holding) {
            BlockPos pos = layout.rackPos(rack);
            FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(server.overworld(), pos);
            if (bay == null)
                throw new VisualTestException("the stock index lists water at " + rack + ", which is no fluid bay");
            int held = bay.millibuckets();
            FluidStack drained = bay.drain(held, false);
            if (drained.getAmount() != held || !IO_FLUID.matches(drained) || bay.millibuckets() != 0)
                throw new VisualTestException("the bay at " + rack + " gave " + drained.getAmount() + " of " + held
                        + " mB of water");
            expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, -held);
            LOGGER.info(PREFIX + "robustness: drained {} mB of water from the bay at {}", held, rack);
        }
        if (!holding.contains(IO_BAY))
            LOGGER.info(PREFIX + "robustness: the water bay at {} held no water", IO_BAY);
    }

    private void startOutputMake(MinecraftServer server, VisualContext context) {
        census(server, "one cobblestone stored for the making output");
        WarehouseControllerBlockEntity controller = controller(server, context);
        if (controller.productionOrders().stream().anyMatch(order -> order.isOpen() && order.makesFluid()))
            throw new VisualTestException("a fluid order is open before the making output was pulsed");
        FluidOutputBlockEntity output = ioOutput(server, context);
        if (!output.demandId().equals(fomDemand))
            throw new VisualTestException("the output's demand id changed before the pulse: " + output.demandId()
                    + " (was " + fomDemand + ")");
        fomDeliveries.clear();
        fomPulses = 0;
        fomDockPos = context.origin();
        fomWatch = ServerTickWatch.start("robustness", this::watchOutputMake);
        fomPulseTick = server.overworld().getGameTime();
        fomPulses = 1;
        pulseTheOutput(server, context, IO_PULSE_MB);
    }

    /** Exactly one open water root order backed by the output, started within {@link #FOM_PULSE_TICKS} of the pulse. */
    private boolean outputMakeStarted(MinecraftServer server, VisualContext context) {
        requireFomWatch().check();
        long waited = server.overworld().getGameTime() - fomPulseTick;
        List<ProductionOrder<ItemKey, RackPosition>> roots = outputRoots(controller(server, context));
        if (roots.isEmpty()) {
            if (waited > FOM_PULSE_TICKS)
                throw new VisualTestException("no order for the output " + waited + " ticks after the pulse, refusal "
                        + controller(server, context).fluidMakeRefusalFor(fomDemand));
            return false;
        }
        ProductionOrder<ItemKey, RackPosition> root = roots.getFirst();
        long making = controller(server, context).fluidMakingMbFor(fomDemand);
        if (roots.size() != 1 || !root.resultFluid().equals(Optional.of(FR_FLUID_ID)) || root.resultAmount() != FR_MB
                || making != FR_MB)
            throw new VisualTestException("the pulse did not start one water order of " + FR_MB + " mB backed by the "
                    + "output: " + roots + ", making " + making + " mB");
        fomOrder = root.id();
        LOGGER.info(PREFIX + "robustness: PASS {} ticks after the pulse one water order {} of {} mB is backed by the "
                + "output's demand {}", waited, fomOrder, FR_MB, fomDemand);
        return true;
    }

    /** The open root orders backed by the output's demand id. */
    private List<ProductionOrder<ItemKey, RackPosition>> outputRoots(WarehouseControllerBlockEntity controller) {
        UUID demand = fomDemand;
        return controller.productionOrders().stream().filter(order -> order.isOpen() && !order.isStep()
                && order.backingRequest().equals(Optional.of(demand))).toList();
    }

    /** The player's machine: the cobblestone leaves the station through its extract-only handler, out of the census. */
    private void takeTheCobblestone(MinecraftServer server, VisualContext context) {
        IItemHandler buffer = fluidStation(server, context).externalHandler();
        int taken = 0;
        for (int slot = 0; slot < buffer.getSlots(); slot++) {
            if (FR_INGREDIENT.matches(buffer.getStackInSlot(slot)))
                taken += buffer.extractItem(slot, 1, false).getCount();
        }
        if (taken != 1)
            throw new VisualTestException("the station held " + taken + " cobblestone, not one");
        expected = SceneItemCensus.plus(expected, FR_INGREDIENT, -1);
        census(server, "the player's machine took the cobblestone out of the station");
    }

    /** The machine's pipe at the intake's back face: the made water enters the census there. */
    private void pumpMadeWaterIntoTheIntake(MinecraftServer server, VisualContext context) {
        FluidIntakeBlockEntity intake = ioIntake(server, context);
        Direction back = intake.facing().getOpposite();
        IFluidHandler face = server.overworld().getCapability(Capabilities.FluidHandler.BLOCK, intake.getBlockPos(),
                back);
        if (face == null)
            throw new VisualTestException("the fluid intake offers no fluid handler at its back (" + back + ")");
        int filled = face.fill(IO_FLUID.toStack(FR_MB), IFluidHandler.FluidAction.EXECUTE);
        if (filled != FR_MB || intake.buffer().millibuckets() != FR_MB)
            throw new VisualTestException("the intake's back took " + filled + " of " + FR_MB + " mB");
        expectedFluid = SceneFluidCensus.plus(expectedFluid, IO_FLUID, FR_MB);
        census(server, "the machine pumped the made water into the fluid intake");
    }

    private boolean stopWhenOutputWaterCarries(MinecraftServer server, VisualContext context) {
        requireFomWatch().check();
        if (!madeWaterCarries(server, context))
            return false;
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(0);
        StackerCraneBlockEntity crane = crane(server, context);
        fomCollectJob = crane.currentJob().orElseThrow().id();
        if (ioIntake(server, context).hasFluid())
            throw new VisualTestException("the collect left made water in the intake");
        LOGGER.info(PREFIX + "robustness: the crane's tank holds {} mB of the output's made water on collect job {} "
                + "({}); the motor stops", crane.tank().millibuckets(), fomCollectJob, crane.craneState().phase());
        return true;
    }

    /**
     * The same collect with the same millibuckets, the same order open with nothing produced and still backed by the
     * output's unchanged demand id, which still has 1000 mB being made and waits with 1000 mB pending.
     */
    private void requireOutputMakeTrip(MinecraftServer server, VisualContext context, String when) {
        requireFomWatch().check();
        StackerCraneBlockEntity crane = crane(server, context);
        if (!madeWaterCarries(server, context)
                || !crane.currentJob().map(job -> job.id().equals(fomCollectJob)).orElse(false))
            throw new VisualTestException(when + " the crane does not carry " + FR_MB + " mB of made water on collect "
                    + "job " + fomCollectJob + ": " + crane.tank().millibuckets() + " mB of " + crane.tank().fluid()
                    + ", job " + crane.currentJob());
        FluidOutputBlockEntity output = ioOutput(server, context);
        UUID demand = output.demandId();
        ProductionOrder<ItemKey, RackPosition> order = outputMakeOrder(server, context);
        long making = controller(server, context).fluidMakingMbFor(demand);
        if (!demand.equals(fomDemand) || !order.isOpen() || order.produced() != 0L
                || !order.backingRequest().equals(Optional.of(demand)) || making != FR_MB
                || output.pendingMb() != IO_PULSE_MB || outputRoots(controller(server, context)).size() != 1)
            throw new VisualTestException(when + " the output's order is not as it was: demand " + demand + " (was "
                    + fomDemand + "), order " + order + ", making " + making + " mB, pending " + output.pendingMb());
        LOGGER.info(PREFIX + "robustness: PASS {} the crane carries {} mB of made water on collect job {}, the order {} "
                + "is open with 0 mB produced, backed by the output's demand {} with {} mB being made", when, FR_MB,
                fomCollectJob, fomOrder, fomDemand, making);
    }

    private ProductionOrder<ItemKey, RackPosition> outputMakeOrder(MinecraftServer server, VisualContext context) {
        return controller(server, context).productionOrders().stream().filter(order -> order.id().equals(fomOrder))
                .findFirst().orElseThrow(() -> new VisualTestException("the output's order " + fomOrder + " is gone: "
                        + controller(server, context).productionOrders()));
    }

    /**
     * On every server tick: at most one open root order backed by the output, no more deliveries for its demand than
     * pulses, and no {@code FILL} job. Reads only chunks that are already loaded (see {@link #watchFluidResult}).
     */
    private void watchOutputMake(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos dock = fomDockPos;
        if (dock == null)
            return;
        if (loadedBlockEntity(level, dock.relative(AISLE.getOpposite()))
                instanceof WarehouseControllerBlockEntity controller) {
            List<ProductionOrder<ItemKey, RackPosition>> roots = outputRoots(controller);
            if (roots.size() > 1)
                throw new VisualTestException(roots.size() + " open root orders are backed by the output: " + roots);
        }
        if (loadedBlockEntity(level, dock) instanceof StackerCraneBlockEntity crane) {
            crane.currentJob().ifPresent(job -> {
                if (job.type() == JobType.FILL)
                    throw new VisualTestException("a FILL job ran during the fluid output make phase: " + job);
                if (job.type() == JobType.TANK_DELIVER && job.requestId().equals(Optional.of(fomDemand))) {
                    fomDeliveries.add(job.id());
                    if (fomDeliveries.size() > fomPulses)
                        throw new VisualTestException(fomDeliveries.size() + " deliveries for " + fomPulses
                                + " pulse(s) at the making output: " + fomDeliveries);
                }
            });
        }
    }

    private ServerTickWatch requireFomWatch() {
        ServerTickWatch running = fomWatch;
        if (running == null)
            throw new VisualTestException("the fluid output make phase's per-tick watch is not running");
        return running;
    }

    // --- merge mode (issue #57, ADR-088) -----------------------------------------------------------------------------

    /** The optimizer of the merge phase: the rack position beside the dock that nothing else uses. */
    private static final RackPosition MERGE_OPTIMIZER = RackPosition.of(0, 0, Side.LEFT);
    /** The two chests the merge item is spread over: the smaller is emptied into the larger, which is its home. */
    private static final RackPosition MERGE_SMALL = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition MERGE_HOME = RackPosition.of(5, 0, Side.LEFT);
    /** An item no other phase moves. */
    private static final ItemKey MERGE_ITEM = ItemKey.of(Items.PRISMARINE_SHARD);
    private static final int MERGE_SMALL_COUNT = 30;
    private static final int MERGE_HOME_COUNT = 50;

    /**
     * <b>A merge order survives a save, quit and rejoin</b> (issue #57, ADR-088): prismarine shards lie in two chests
     * (30 and 50), an optimizer is asked to merge them, and the world is saved while the crane carries the 30 to the
     * chest holding 50. After the rejoin the controller must still hold the order <i>as a merge order</i> (the mode is
     * saved only for a merge, so an optimise order would be a different, silent failure), the crane's trip lands, the
     * order finishes, the small chest is empty and the census is exact at every step. The optimizer is taken out again
     * so the phases after this one see the warehouse they always saw.
     */
    private void mergeOrder(VisualScript script) {
        script.server("robustness: place an optimizer and spread prismarine over two chests", this::buildMergeScene)
                .serverUntil("robustness: wait until the controller indexed the prismarine in two places",
                        this::mergeSceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: baseline census with the prismarine", (server, context) -> {
                    expected = SceneItemCensus.take(server.overworld(), censusBox);
                    census(server, "the merge scene before the order");
                })
                .server("robustness: ask the optimizer to merge the prismarine", this::startMerge)
                .serverUntil("robustness: wait until the crane carries the merge trip", this::mergeCarries,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census while the merge trip is carried",
                        (server, context) -> census(server, "a merge trip under way"))
                .server("robustness: save the world in the middle of the merge trip",
                        (server, context) -> server.saveEverything(true, true, true));
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: the merge order came back as a merge order", (server, context) -> {
                    OptimizerOrder<ItemKey, RackPosition> order = mergeOrderOf(server, context);
                    if (order.mode() != OptimizerOrder.Mode.MERGE)
                        throw new VisualTestException("the merge order came back as " + order);
                    LOGGER.info(PREFIX + "robustness PASS: the merge order was saved and read back as MERGE: {}", order);
                })
                .server("robustness: census after save, quit and rejoin during a merge trip",
                        (server, context) -> census(server, "save, quit and rejoin during a merge trip"))
                .serverUntil("robustness: wait until the merge finished", this::mergeFinished, JOB_TIMEOUT_TICKS)
                .server("robustness: the prismarine lies in its home and the small chest is empty", (server, context) -> {
                    ServerLevel level = server.overworld();
                    if (chestCount(level, context.origin(), MERGE_SMALL) != 0
                            || chestCount(level, context.origin(), MERGE_HOME) != MERGE_SMALL_COUNT + MERGE_HOME_COUNT)
                        throw new VisualTestException("after the merge the chests hold "
                                + chestCount(level, context.origin(), MERGE_SMALL) + " and "
                                + chestCount(level, context.origin(), MERGE_HOME) + " prismarine");
                    LOGGER.info(PREFIX + "robustness PASS: the merge trip landed after the rejoin, the small chest is "
                            + "empty");
                    census(server, "the merge finished after the rejoin");
                })
                .server("robustness: take the optimizer out again", (server, context) -> {
                    server.overworld().destroyBlock(layout(context.origin()).rackPos(MERGE_OPTIMIZER), false);
                });
    }

    private void buildMergeScene(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BranchLayout layout = layout(context.origin());
        level.setBlockAndUpdate(layout.rackPos(MERGE_OPTIMIZER), WareworksBlocks.WAREHOUSE_OPTIMIZER.getDefaultState()
                .setValue(WarehouseOptimizerBlock.FACING, layout.sideDirection(MERGE_OPTIMIZER.side()).getOpposite()));
        putIntoChest(level, context.origin(), MERGE_SMALL, MERGE_SMALL_COUNT);
        putIntoChest(level, context.origin(), MERGE_HOME, MERGE_HOME_COUNT);
    }

    private static void putIntoChest(ServerLevel level, BlockPos dock, RackPosition rack, int count) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, chestPos(dock, rack), null);
        if (handler == null || !ItemHandlerHelper.insertItem(handler, MERGE_ITEM.toStack(count), false).isEmpty())
            throw new VisualTestException("the chest behind " + rack + " did not take " + count + " prismarine");
    }

    private static BlockPos chestPos(BlockPos dock, RackPosition rack) {
        BranchLayout layout = layout(dock);
        return layout.rackPos(rack).relative(layout.sideDirection(rack.side()));
    }

    private static long chestCount(ServerLevel level, BlockPos dock, RackPosition rack) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, chestPos(dock, rack), null);
        long count = 0;
        for (int slot = 0; handler != null && slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (MERGE_ITEM.matches(stack))
                count += stack.getCount();
        }
        return count;
    }

    private boolean mergeSceneReady(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controller(server, context);
        return sceneReady(server, context) && craneIdleAndInputEmpty(server, context)
                && controller.countOf(MERGE_ITEM) == MERGE_SMALL_COUNT + MERGE_HOME_COUNT
                && controller.optimizerPlaces(List.of(MERGE_ITEM)).equals(List.of(2))
                && controller.locationAt(layout(context.origin()).rackPos(MERGE_OPTIMIZER)).isPresent();
    }

    private void startMerge(MinecraftServer server, VisualContext context) {
        WarehouseOptimizerBlockEntity optimizer = WareworksBlockEntityTypes.WAREHOUSE_OPTIMIZER
                .getNullable(server.overworld(), layout(context.origin()).rackPos(MERGE_OPTIMIZER));
        if (optimizer == null
                || !optimizer.optimise(List.of(MERGE_ITEM), OptimizerOrder.Mode.MERGE)
                        .equals(Optional.of(OptimizerOrders.Start.STARTED)))
            throw new VisualTestException("the merge order did not start");
    }

    private boolean mergeCarries(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.heldItems().count(MERGE_ITEM) > 0
                && crane.currentJob().map(job -> job.type() == JobType.RELOCATE).orElse(false);
    }

    private boolean mergeFinished(MinecraftServer server, VisualContext context) {
        return craneIdleAndInputEmpty(server, context)
                && mergeOrderOf(server, context).state() == OptimizerOrder.State.FINISHED;
    }

    private OptimizerOrder<ItemKey, RackPosition> mergeOrderOf(MinecraftServer server, VisualContext context) {
        return controller(server, context).optimizerOrder(layout(context.origin()).rackPos(MERGE_OPTIMIZER))
                .orElseThrow(() -> new VisualTestException("the warehouse keeps no order of the merge optimizer"));
    }

    // --- package mode (issue #40, ADR-086) ---------------------------------------------------------------------------

    /** Boxes of the package-mode phase: one per crane trip, so one trip is cut by the unload and a later one by the save. */
    private static final int PM_BOXES = 4;
    /** A stack the input must refuse whole in package mode (it never enters the scene), and takes again once it is off. */
    private static final ItemKey PM_LOOSE = ItemKey.of(Items.BRICK);
    /** The folder a world's own server configs live in; a file there overrides the global one for that world only. */
    private static final String PM_SERVER_CONFIG = "serverconfig";
    /** Every box of the phase, by its exact identity, and how many of each the scene holds (the box rule). */
    private volatile Map<ItemKey, Long> expectedBoxes = Map.of();
    private volatile java.util.UUID pmOrderId;
    private volatile long pmDeliveredBefore;
    private volatile long pmLooseBefore;
    private volatile WarehouseTerminalBlockEntity pmTerminalBeforeUnload;
    /** Torches in the terminal before the order that drains in package mode (review fix, owner decision E2). */
    private volatile long pmTorchesBefore;

    /**
     * <b>Package mode survives a chunk unload and a save, quit and rejoin</b> (issue #40, ADR-086).
     * <p>
     * The switch is a world-load setting ({@code worldRestart()}), so the phase writes it into this world's own
     * {@code serverconfig} folder while the world is closed and rejoins. In package mode it offers the input a loose
     * stack (refused whole: nothing of it enters the scene), feeds {@value #PM_BOXES} sealed boxes addressed to the
     * package door's sign through the input's capability as a funnel would, and orders them all with one click on their
     * address row to the door. The order is the terminal's own state, saved with the terminal only while it is open, so a
     * chunk unload and a save, quit and rejoin, each in the middle of a crane trip, must give it back with its id and
     * its count. Every box is followed as a thing of its own after every step ({@link SceneItemCensus#boxes}), on top of
     * the plain census. Then the switch is taken out of the file again, and the next world load is back to normal: the
     * input takes a loose stack again.
     */
    private void packageMode(VisualScript script) {
        // Work open at load (owner decision E2, review fix): a torch order through the crafter feeder is opened with the
        // switch off and saved with a batch in the Crafter; after the rejoin in package mode its machine's loose results
        // must still come back through the warehouse input, be stored and finish the order, with the craft ledger exact.
        script.server("robustness: slow the feeder down for the order that drains in package mode",
                        (server, context) -> feederMotor(server.overworld(), context.origin()).generatedSpeed
                                .setValue(FEEDER_SLOW_RPM))
                .server("robustness: store coal and sticks for the order that drains",
                        (server, context) -> refill(server, context, feederFill()))
                .serverUntil("robustness: wait until the coal and sticks for the drained order are stored",
                        this::craneIdleAndInputEmpty, JOB_TIMEOUT_TICKS)
                .server("robustness: census before the drained order",
                        (server, context) -> census(server, "the coal and sticks for the drained order were stored"))
                .server("robustness: order torches through the crafter feeder before the switch", (server, context) -> {
                    pmTorchesBefore = terminal(server, context).bufferedItems().count(FEEDER_TORCH);
                    orderFeederTorches(server, context);
                })
                .serverUntil("robustness: wait until the feeder laid the order that drains into the Crafter",
                        this::feederLaid, JOB_TIMEOUT_TICKS)
                .server("robustness: a batch lies in the Crafter before the switch",
                        (server, context) -> requireFeederBatch(server, context, "before package mode was switched "
                                + "on"));
        script.server("robustness: census before package mode", (server, context) -> {
                    // On the craft ledger: the slow feeder may already have crafted a run of the open order.
                    feederCensus(server, "before package mode was switched on");
                    expectedBoxes = SceneItemCensus.boxes(server.overworld(), censusBox);
                    if (WareworksConfig.packageModeEnabled())
                        throw new VisualTestException("package mode is on before this phase switched it on");
                })
                .server("robustness: save the world before switching package mode on",
                        (server, context) -> server.saveEverything(true, true, true));
        VisualWorld.reload(script, worldProfile(), atTitle -> atTitle.client(
                "robustness: write [packageMode] enabled = true into the closed world's serverconfig",
                context -> writePackageModeConfig(context, true)));
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded in package mode", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: package mode is on after the rejoin", (server, context) -> {
                    if (!WareworksConfig.packageModeEnabled())
                        throw new VisualTestException("the rejoined world does not read package mode from its own "
                                + "serverconfig");
                    pmFeederCensus(server, "package mode switched on at the world load");
                    requireFeederBatch(server, context, "after the rejoin in package mode");
                })
                .server("robustness: speed the feeder up so the order open at load drains",
                        (server, context) -> feederMotor(server.overworld(), context.origin()).generatedSpeed
                                .setValue(FEEDER_FAST_RPM))
                .serverUntil("robustness: wait until the order open at load finished in package mode",
                        this::feederOrderDone, JOB_TIMEOUT_TICKS)
                .server("robustness: the drained order's torches came back, were stored and delivered",
                        (server, context) -> {
                            long torches = terminal(server, context).bufferedItems().count(FEEDER_TORCH)
                                    - pmTorchesBefore;
                            if (torches != (long) FEEDER_RUNS * TORCHES_PER_RUN)
                                throw new VisualTestException("robustness FAIL: the order open at load delivered "
                                        + torches + " torches in package mode instead of "
                                        + FEEDER_RUNS * TORCHES_PER_RUN);
                            int crafted = feederCensus(server, "the order open at load drained in package mode");
                            if (crafted != FEEDER_RUNS)
                                throw new VisualTestException(crafted + " torch crafts on the ledger instead of "
                                        + FEEDER_RUNS);
                            if (!controller(server, context).packageModeDrainAllowance().isEmpty())
                                throw new VisualTestException("the finished order still lets loose items in: "
                                        + controller(server, context).packageModeDrainAllowance());
                            LOGGER.info(PREFIX + "robustness: PASS the order open at load drained in package mode: "
                                    + "{} torches came back through the input, {} crafts on the ledger", torches,
                                    crafted);
                            pmCensus(server, "the order open at load drained in package mode");
                        })
                .server("robustness: a loose stack is refused whole at the input", this::pmLooseRefused)
                .server("robustness: feed " + PM_BOXES + " sealed boxes for the door through the input",
                        this::pmFeedBoxes)
                .serverUntil("robustness: wait until the boxes are stored", this::pmBoxesStored, JOB_TIMEOUT_TICKS)
                .server("robustness: census with the boxes stored",
                        (server, context) -> pmCensus(server, "sealed boxes stored in package mode"))
                .server("robustness: order every box with one click on its address row to the door",
                        this::pmStartOrder)
                .serverUntil("robustness: wait until the crane carries a box to the door", this::pmCarriesToTheDoor,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: remember the order and move the camera far away", (server, context) -> {
                    pmDeliveredBefore = pmOpenOrder(server, context, "before the camera left").delivered();
                    dockBeforeUnload = crane(server, context);
                    pmTerminalBeforeUnload = terminal(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until the aisle with the address order really unloads",
                        (server, context) -> dockUnloaded(server, context) && pmTerminalBeforeUnload.isRemoved(),
                        UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded again", this::sceneLoaded, CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the address order was read from the save again", (server, context) -> {
                    if (terminal(server, context) == pmTerminalBeforeUnload)
                        throw new VisualTestException("the terminal block entity was never unloaded and read again");
                    pmOrderCameBack(server, context, "the chunk round trip");
                    pmCensus(server, "chunk unload and reload while an address order ran");
                })
                .serverUntil("robustness: wait until the crane carries a later box to the door",
                        (server, context) -> pmOpenOrder(server, context, "before a later trip").delivered()
                                > pmDeliveredBefore && pmCarriesToTheDoor(server, context), JOB_TIMEOUT_TICKS)
                .server("robustness: save the world in the middle of the address order", (server, context) -> {
                    pmDeliveredBefore = pmOpenOrder(server, context, "before the save").delivered();
                    server.saveEverything(true, true, true);
                    LOGGER.info(PREFIX + "robustness: saving with the address order at {} of {}", pmDeliveredBefore,
                            PM_BOXES);
                });
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded after the reload", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that the address order came back after the rejoin", (server, context) -> {
                    if (!WareworksConfig.packageModeEnabled())
                        throw new VisualTestException("package mode is off after the rejoin");
                    pmOrderCameBack(server, context, "the save, quit and rejoin");
                    pmCensus(server, "save, quit and rejoin while an address order ran");
                })
                .serverUntil("robustness: wait until the address order finished", (server, context) ->
                        !terminal(server, context).hasOpenPackageOrder() && craneIdleAndEmpty(server, context),
                        JOB_TIMEOUT_TICKS)
                .server("robustness: the door holds exactly the boxes, sealed", this::pmAssertDelivered)
                .server("robustness: save the world before switching package mode off",
                        (server, context) -> server.saveEverything(true, true, true));
        VisualWorld.reload(script, worldProfile(), atTitle -> atTitle.client(
                "robustness: take package mode out of the closed world's serverconfig",
                context -> writePackageModeConfig(context, false)));
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until the aisle is loaded with package mode off", this::sceneLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: package mode is off again and the boxes are where they were", (server, context) -> {
                    if (WareworksConfig.packageModeEnabled())
                        throw new VisualTestException("package mode is still on after its file was removed");
                    pmCensus(server, "package mode switched off at the world load");
                })
                .server("robustness: a loose stack goes into the input again", (server, context) -> {
                    pmLooseBefore = controller(server, context).stockIndex().count(PM_LOOSE);
                    refill(server, context, List.of(PM_LOOSE.toStack(STACK)));
                })
                .serverUntil("robustness: wait until the loose stack is stored", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after package mode", (server, context) -> {
                    // An earlier phase stores bricks too, so the stack is measured as what it added.
                    long stored = controller(server, context).stockIndex().count(PM_LOOSE) - pmLooseBefore;
                    if (stored != STACK)
                        throw new VisualTestException("the loose stack was not stored with package mode off: "
                                + stored + " of " + STACK);
                    pmCensus(server, "a loose stack stored again with package mode off");
                });
    }

    /**
     * Writes (or, for {@code on == false}, removes) the world's own server config with package mode on. Run at the
     * title screen, so no running server ever sees the file change; the next world load reads it.
     */
    private static void writePackageModeConfig(VisualContext context, boolean on) throws java.io.IOException {
        java.nio.file.Path folder = context.minecraft().getLevelSource().getBaseDir()
                .resolve(VisualWorldProfile.camera().worldFolder()).resolve(PM_SERVER_CONFIG);
        java.nio.file.Path file = folder.resolve(dev.wareworks.Wareworks.ID + "-server.toml");
        if (!on) {
            java.nio.file.Files.deleteIfExists(file);
            LOGGER.info(PREFIX + "robustness: removed {}", file);
            return;
        }
        java.nio.file.Files.createDirectories(folder);
        java.nio.file.Files.writeString(file, """
                # Written by the Wareworks robustness run (issue #40): package mode is read at the world load, so this
                # throw-away world gets it in its own serverconfig folder; the phase removes the file again.
                [packageMode]
                \tenabled = true
                """, java.nio.charset.StandardCharsets.UTF_8);
        LOGGER.info(PREFIX + "robustness: wrote {}", file);
    }

    /** The plain census, and every box of the scene as itself. */
    /** {@link #pmCensus} on the craft ledger of the feeder order that is open ({@link #feederCensus}). */
    private void pmFeederCensus(MinecraftServer server, String step) {
        feederCensus(server, step);
        checkBoxes(server, step);
    }

    private void pmCensus(MinecraftServer server, String step) {
        census(server, step);
        checkBoxes(server, step);
    }

    /** Every box is still there as itself ({@link SceneItemCensus#boxes}). */
    private void checkBoxes(MinecraftServer server, String step) {
        Map<ItemKey, Long> actual = SceneItemCensus.boxes(server.overworld(), censusBox);
        if (!actual.equals(expectedBoxes)) {
            LOGGER.error(PREFIX + "robustness FAIL: {}: boxes expected {} but found {}", step,
                    SceneItemCensus.describe(expectedBoxes), SceneItemCensus.describe(actual));
            throw new VisualTestException("a box was lost, duplicated or changed after " + step + ": expected "
                    + SceneItemCensus.describe(expectedBoxes) + " but found " + SceneItemCensus.describe(actual));
        }
        LOGGER.info(PREFIX + "robustness PASS: {} (boxes as themselves: {})", step, actual.values().stream()
                .mapToLong(Long::longValue).sum());
    }

    private void pmLooseRefused(MinecraftServer server, VisualContext context) {
        BlockPos input = layout(context.origin()).rackPos(INPUT);
        IItemHandler handler = server.overworld().getCapability(Capabilities.ItemHandler.BLOCK, input, null);
        if (handler == null)
            throw new VisualTestException("the warehouse input has no item handler");
        ItemStack offered = PM_LOOSE.toStack(STACK);
        ItemStack rest = ItemHandlerHelper.insertItem(handler, offered.copy(), false);
        if (rest.getCount() != STACK)
            throw new VisualTestException("the input took " + (STACK - rest.getCount()) + " loose " + PM_LOOSE
                    + " in package mode");
        pmCensus(server, "a loose stack refused whole at the input");
    }

    private void pmFeedBoxes(MinecraftServer server, VisualContext context) {
        List<ItemStack> boxes = new ArrayList<>();
        for (int box = 0; box < PM_BOXES; box++) {
            ItemStack stack = com.simibubi.create.content.logistics.box.PackageItem.containing(
                    List.of(new ItemStack(Items.FLINT, 3 + box), new ItemStack(Items.CLAY_BALL, 2)));
            com.simibubi.create.content.logistics.box.PackageItem.addAddress(stack, DOOR_ADDRESS);
            boxes.add(stack);
        }
        Map<ItemKey, Long> nextBoxes = new java.util.HashMap<>(expectedBoxes);
        for (ItemStack box : boxes)
            nextBoxes.merge(ItemKey.of(box), 1L, Long::sum);
        expectedBoxes = nextBoxes;
        refill(server, context, boxes);
    }

    private boolean pmBoxesStored(MinecraftServer server, VisualContext context) {
        if (!craneIdleAndInputEmpty(server, context))
            return false;
        WarehouseControllerBlockEntity controller = controller(server, context);
        return expectedBoxes.keySet().stream().filter(key -> DOOR_ADDRESS.equals(
                        com.simibubi.create.content.logistics.box.PackageItem.getAddress(key.toStack())))
                .allMatch(key -> controller.stockIndex().count(key) == 1L);
    }

    /** One click on the door address's row, to the door, through the menu's payload entry as the screen sends it. */
    private void pmStartOrder(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        ServerPlayer player = context.serverPlayer(server);
        BlockPos at = layout(context.origin()).rackPos(TERMINAL);
        teleport(server, context, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
        if (!terminal.openScreen(player) || !(player.containerMenu instanceof WarehouseTerminalMenu menu))
            throw new VisualTestException("the terminal screen could not be opened for the camera player");
        Optional<TerminalRequestOutcome> answer = WarehouseTerminalMenu.submitRequest(player, menu.containerId,
                dev.wareworks.content.packagemode.PackageGroupKey.of(DOOR_ADDRESS), PM_BOXES,
                RequestAcknowledgement.NONE, Optional.of(doorPos(context)));
        player.closeContainer();
        moveToBuildSite(server, context);
        RequestResult result = answer.flatMap(TerminalRequestOutcome::result)
                .orElseThrow(() -> new VisualTestException("the click on the address row got no answer"));
        if (!result.isAccepted() || !terminal.hasOpenPackageOrder()
                || terminal.packageOrderState().wanted() != PM_BOXES)
            throw new VisualTestException("the click on the address row should order " + PM_BOXES + " boxes: "
                    + result + ", " + terminal.packageOrderState());
        pmOrderId = terminal.packageOrderState().id();
        LOGGER.info(PREFIX + "robustness: the address order started: {} boxes for '{}' to the door, id {}", PM_BOXES,
                DOOR_ADDRESS, pmOrderId);
    }

    private dev.wareworks.content.station.TerminalPackageOrderState pmOpenOrder(MinecraftServer server,
            VisualContext context, String moment) {
        var state = terminal(server, context).packageOrderState();
        if (!state.isOpen() || !state.id().equals(pmOrderId))
            throw new VisualTestException("the address order is not open " + moment + ": " + state);
        return state;
    }

    private boolean pmCarriesToTheDoor(MinecraftServer server, VisualContext context) {
        pmOpenOrder(server, context, "while the crane was awaited");
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.heldItems().entries().stream().anyMatch(entry -> expectedBoxes.containsKey(entry.key()))
                && crane.currentJob().map(job -> job.target().equals(DOOR)).orElse(false);
    }

    /**
     * After an interruption the address order is the one that was saved (same id, all boxes wanted, nothing delivered
     * forgotten), or it already ended with every box in the door's port.
     */
    private void pmOrderCameBack(MinecraftServer server, VisualContext context, String after) {
        var state = terminal(server, context).packageOrderState();
        long inPort = pmBoxesInPort(server, context);
        if (!state.isOpen()) {
            if (inPort != PM_BOXES)
                throw new VisualTestException("the address order is gone after " + after + " with " + inPort
                        + " boxes at the door");
            LOGGER.info(PREFIX + "robustness: PASS the address order came back after {} and finished already", after);
            return;
        }
        if (!state.id().equals(pmOrderId) || state.wanted() != PM_BOXES || state.delivered() < pmDeliveredBefore)
            throw new VisualTestException("the address order came back as " + state + " after " + after + ", with "
                    + pmDeliveredBefore + " delivered before");
        if (inPort != state.delivered())
            throw new VisualTestException("the door holds " + inPort + " boxes but the order counts "
                    + state.delivered() + " after " + after);
        LOGGER.info(PREFIX + "robustness: PASS the address order came back after {}: {} of {} boxes at the door ({} "
                + "before)", after, state.delivered(), state.wanted(), pmDeliveredBefore);
    }

    private long pmBoxesInPort(MinecraftServer server, VisualContext context) {
        var buffer = port(server, context).bufferedItems();
        return buffer.keys().stream().filter(key -> DOOR_ADDRESS.equals(
                        com.simibubi.create.content.logistics.box.PackageItem.getAddress(key.toStack())))
                .mapToLong(buffer::count).sum();
    }

    private void pmAssertDelivered(MinecraftServer server, VisualContext context) {
        long inPort = pmBoxesInPort(server, context);
        if (inPort != PM_BOXES)
            throw new VisualTestException("the door's port holds " + inPort + " boxes instead of " + PM_BOXES);
        for (ItemKey key : expectedBoxes.keySet())
            if (DOOR_ADDRESS.equals(com.simibubi.create.content.logistics.box.PackageItem.getAddress(key.toStack()))
                    && controller(server, context).stockIndex().count(key) != 0L)
                throw new VisualTestException("a box at the door is still counted in stock: " + key);
        pmCensus(server, "the address order finished after both interruptions");
    }

    // --- two cranes in flight (issue #14, ADR-075) --------------------------------------------------------------------

    /** Where the second dock stands: one block beyond the last rail, facing back along the aisle. */
    private static final int MEMBER_X = RAILS + 1;
    /** The second dock's own input, beside its dock block: only that dock's crane serves it. */
    private static final Side MEMBER_INPUT_SIDE = Side.RIGHT;
    /** The rack the stranded leg stores into, dedicated to its item so the trip runs far enough from the dock. */
    private static final RackPosition STRANDED_RACK = RackPosition.of(3, 0, Side.LEFT);
    /** How far from its dock crane 2 must be, carrying, before the rail behind it is closed. */
    private static final double WEST_OF_THE_CUT = RAILS - 1.5;
    /** The block the second dock's motor replaced, put back when the phase takes its scaffolding down. */
    private volatile BlockState groundBelowMember = Blocks.AIR.defaultBlockState();
    private volatile StackerCraneBlockEntity memberBeforeUnload;

    private static List<ItemStack> firstCraneFill() {
        return List.of(new ItemStack(Items.FLINT, STACK), new ItemStack(Items.FLINT, STACK));
    }

    private static List<ItemStack> secondCraneFill() {
        return List.of(new ItemStack(Items.PRISMARINE_SHARD, STACK), new ItemStack(Items.PRISMARINE_SHARD, STACK));
    }

    private static List<ItemStack> strandedFill() {
        return List.of(new ItemStack(Items.PRISMARINE_CRYSTALS, STACK));
    }

    /**
     * <b>Two cranes in flight</b> (issue #14, ADR-075 §13, §18): the persistence and the failure cases of a warehouse with
     * two cranes, each of them with both machines carrying, counted by the census before and after.
     * <ol>
     *   <li>A second dock at the far end of the aisle, facing back, with its own motor and its own input beside it;
     *       the controller lists two cranes.</li>
     *   <li>Both inputs filled: crane 1 stores from the input beside its dock, crane 2 from the one beside its own, and
     *       the world is saved while <b>both</b> carry, quit and rejoined. Both claims come back, no block is shared,
     *       both finish. Crane 2's motor stops the tick it picks up and runs again the tick crane 1 carries too, so
     *       the overlap is certain rather than a race of a tick or two.</li>
     *   <li>The same with a chunk round trip: both docks unload with both carrying, and come back as new block
     *       entities read from the save.</li>
     *   <li>The second dock is broken while its crane carries: the head drops at the dock and is counted; the warehouse
     *       is one crane again and the first dock's save carries no traffic tag. The dropped items are put into crane
     *       1's input, as a player would, and stored.</li>
     *   <li>The dock is placed again; its crane carries a stack towards a rack dedicated to it, far from the dock, and
     *       the last rail before its dock is closed behind it: it is stranded, finishes on the warehouse's side, and
     *       rejoins once the rail is open again.</li>
     *   <li>The second dock, its motor and its input are taken down again, so the phases after this one see the
     *       warehouse they were written for.</li>
     * </ol>
     * Every poll that reads both machines asserts that they never cover one block.
     */
    private void twoCranesInFlight(VisualScript script) {
        script.server("robustness: place a second dock with its own input at the far end of the aisle",
                        this::placeMemberDock)
                .serverUntil("robustness: wait until the warehouse has two cranes", this::twoCranesReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: census with two cranes",
                        (server, context) -> census(server, "a second dock joined the warehouse"))
                // Save, quit and rejoin with both in flight.
                .server("robustness: fill both inputs", this::fillBothInputs)
                .serverUntil("robustness: wait until crane 2 carries and hold it there", this::holdWhenMemberCarries,
                        JOB_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until both cranes carry", this::bothCarryReleasingMember,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: save the world with both cranes in flight",
                        (server, context) -> server.saveEverything(true, true, true));
        VisualWorld.reload(script, worldProfile());
        script.server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until both cranes are loaded after the reload", this::twoCranesLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: census after save, quit and rejoin with two cranes",
                        (server, context) -> census(server, "save, quit and rejoin with both cranes in flight"))
                .serverUntil("robustness: wait until both resumed jobs finished", this::bothIdleAndInputsEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after both resumed jobs finished",
                        (server, context) -> census(server, "both jobs finished after the rejoin"))
                // A chunk round trip with both in flight.
                .server("robustness: fill both inputs again", this::fillBothInputs)
                .serverUntil("robustness: wait until crane 2 carries again and hold it there",
                        this::holdWhenMemberCarries, JOB_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until both cranes carry again", this::bothCarryReleasingMember,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: remember both docks and move the camera far away", (server, context) -> {
                    dockBeforeUnload = crane(server, context);
                    memberBeforeUnload = member(server, context);
                    moveAway(server, context);
                })
                .serverUntil("robustness: wait until both docks really unload", this::bothDocksUnloaded,
                        UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .server("robustness: move the camera back to the aisle", RobustnessVisualScenario::moveToBuildSite)
                .serverUntil("robustness: wait until both cranes are loaded again", this::twoCranesLoaded,
                        CHUNK_TIMEOUT_TICKS)
                .server("robustness: check that both docks were read from the save again", this::assertBothReloaded)
                .server("robustness: census after the chunk round trip with two cranes",
                        (server, context) -> census(server, "chunk unload and reload with both cranes in flight"))
                .serverUntil("robustness: wait until both interrupted jobs finished", this::bothIdleAndInputsEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after both interrupted jobs finished",
                        (server, context) -> census(server, "both jobs finished after the chunk round trip"))
                // The second dock broken mid job.
                .server("robustness: fill the second dock's input",
                        (server, context) -> refillMember(server, context, secondCraneFill()))
                .serverUntil("robustness: wait until crane 2 carries", this::memberCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: break the second dock while its crane carries", this::breakMemberDock)
                .waitTicks(DROP_SETTLE_TICKS)
                .server("robustness: census after the second dock was broken mid job",
                        (server, context) -> census(server, "the second dock broken while its crane carried"))
                .serverUntil("robustness: wait until the warehouse is one crane again", this::oneCraneAgain,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: check that the first dock saves nothing of several cranes",
                        this::assertOneCraneSave)
                .server("robustness: put the dropped items into crane 1's input", this::gatherDropped)
                .serverUntil("robustness: wait until crane 1 stored them", this::craneIdleAndInputEmpty,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: census after crane 1 stored what the broken dock dropped",
                        (server, context) -> census(server, "the first crane stored what the broken dock dropped"))
                // Placed again, and a rail closed between its machine and its dock.
                .server("robustness: place the second dock again", this::placeMemberDockAgain)
                .serverUntil("robustness: wait until the warehouse has two cranes again", this::twoCranesReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until what the second input still held is stored",
                        this::bothIdleAndInputsEmpty, JOB_TIMEOUT_TICKS)
                .server("robustness: dedicate a rack to the stranded leg and fill the second input",
                        this::startStrandedLeg)
                .serverUntil("robustness: wait until crane 2 carries away from its dock", this::memberCarriesWest,
                        JOB_TIMEOUT_TICKS)
                .server("robustness: close the last rail before the second dock",
                        (server, context) -> wrenchLastRail(server, context, true))
                .serverUntil("robustness: wait until crane 2 is stranded", this::memberStranded,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: census with a stranded crane",
                        (server, context) -> census(server, "a rail closed between crane 2 and its dock"))
                .serverUntil("robustness: wait until the stranded crane finished on the warehouse's side",
                        this::memberIdleAndEmpty, JOB_TIMEOUT_TICKS)
                .server("robustness: census after the stranded crane finished",
                        (server, context) -> census(server, "the stranded crane finished its job"))
                .server("robustness: open the rail again", (server, context) -> wrenchLastRail(server, context, false))
                .serverUntil("robustness: wait until crane 2 reaches its dock again", this::memberRejoined,
                        SCENE_READY_TIMEOUT_TICKS)
                .serverUntil("robustness: wait until both cranes are idle with the rail open",
                        this::bothIdleAndInputsEmpty, JOB_TIMEOUT_TICKS)
                .server("robustness: census after the stranded crane rejoined",
                        (server, context) -> census(server, "the stranded crane rejoined"))
                // The scaffolding comes down again.
                .server("robustness: take the second dock, its motor and its input down", this::removeMemberDock)
                .serverUntil("robustness: wait until the warehouse is the one it was", this::sceneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: census after the two-crane phase",
                        (server, context) -> census(server, "the warehouse is one crane again after the two-crane "
                                + "phase"));
    }

    private void placeMemberDock(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos member = memberDockPos(context);
        groundBelowMember = level.getBlockState(member.below());
        level.setBlockAndUpdate(member.below(),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP));
        motor(level, member).generatedSpeed.setValue(MOTOR_RPM);
        level.setBlockAndUpdate(memberInputPos(context), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, layout(context.origin()).sideDirection(MEMBER_INPUT_SIDE)
                        .getOpposite()));
        placeMemberDockAgain(server, context);
    }

    private void placeMemberDockAgain(MinecraftServer server, VisualContext context) {
        server.overworld().setBlockAndUpdate(memberDockPos(context), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE.getOpposite()));
    }

    /** Both cranes linked, the second one a member, and every member of the warehouse read. */
    private boolean twoCranesReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                controllerPos(context));
        StackerCraneBlockEntity one = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, context.origin());
        StackerCraneBlockEntity two = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level,
                memberDockPos(context));
        if (controller == null || one == null || two == null)
            return false;
        assertApart(one, two);
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && controller.craneCount() == 2 && two.isMember()
                && two.isControllerLinked() && one.isControllerLinked()
                // The input, the one the feeder's Crafter outputs into, and crane 2's own.
                && controller.inputStations().size() == 3;
    }

    private boolean twoCranesLoaded(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        return level.isLoaded(context.origin()) && level.isLoaded(memberDockPos(context))
                && SceneItemCensus.isFullyLoaded(level, censusBox) && twoCranesReady(server, context);
    }

    private void fillBothInputs(MinecraftServer server, VisualContext context) {
        refill(server, context, firstCraneFill());
        refillMember(server, context, secondCraneFill());
    }

    /** Like {@link #refill}, into the second dock's own input. */
    private void refillMember(MinecraftServer server, VisualContext context, List<ItemStack> stacks) {
        expected = SceneItemCensus.plusAll(expected, stacks);
        insertInto(server.overworld(), memberInputPos(context), stacks.stream().map(ItemStack::copy).toList());
    }

    private static void insertInto(ServerLevel level, BlockPos pos, List<ItemStack> stacks) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null)
            throw new VisualTestException("no item handler at " + pos);
        for (ItemStack stack : stacks) {
            ItemStack rest = ItemHandlerHelper.insertItem(handler, stack, false);
            if (!rest.isEmpty())
                throw new VisualTestException("the inventory at " + pos + " refused " + rest);
        }
    }

    private boolean bothCarry(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity one = crane(server, context);
        StackerCraneBlockEntity two = member(server, context);
        assertApart(one, two);
        return !one.heldItems().isEmpty() && !two.heldItems().isEmpty();
    }

    /**
     * Crane 2 carries, and its motor stops in the same tick, so it stands with its load until crane 1 carries too.
     * <p>
     * Without the hold, "both carry" was a race: crane 2's trip from its input to the rack beside it is a few ticks
     * long, crane 1 first drives to its own input, and the poll (every other tick) missed an overlap of a tick or two
     * in about one run of three, timing the step out with both cranes idle and every item stored.
     */
    private boolean holdWhenMemberCarries(MinecraftServer server, VisualContext context) {
        if (!memberCarries(server, context))
            return false;
        motor(server.overworld(), memberDockPos(context)).generatedSpeed.setValue(0);
        LOGGER.info(PREFIX + "robustness: crane 2 carries ({}); its motor stops until crane 1 carries too",
                member(server, context).craneState().phase());
        return true;
    }

    /**
     * {@link #bothCarry}, and when it holds, crane 2's motor runs again in the same tick (see
     * {@link #holdWhenMemberCarries}).
     */
    private boolean bothCarryReleasingMember(MinecraftServer server, VisualContext context) {
        if (!bothCarry(server, context))
            return false;
        motor(server.overworld(), memberDockPos(context)).generatedSpeed.setValue(MOTOR_RPM);
        return true;
    }

    private boolean memberCarries(MinecraftServer server, VisualContext context) {
        return !member(server, context).heldItems().isEmpty();
    }

    /** Crane 2 carries and has driven far enough from its dock that the rail behind it can be closed. */
    private boolean memberCarriesWest(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity two = member(server, context);
        assertApart(crane(server, context), two);
        CraneState<?, ?> state = two.craneState();
        return !two.heldItems().isEmpty() && state.phase() == CranePhase.TRAVEL_TO_TARGET
                && state.pose().x() < WEST_OF_THE_CUT;
    }

    private boolean bothIdleAndInputsEmpty(MinecraftServer server, VisualContext context) {
        if (!craneIdleAndInputEmpty(server, context) || !memberIdleAndEmpty(server, context))
            return false;
        WarehouseInputBlockEntity input = WareworksBlockEntityTypes.WAREHOUSE_INPUT.getNullable(server.overworld(),
                memberInputPos(context));
        return input != null && input.bufferedItems().isEmpty();
    }

    private boolean memberIdleAndEmpty(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity two = member(server, context);
        assertApart(crane(server, context), two);
        return two.craneState().phase() == CranePhase.IDLE && two.currentJob().isEmpty() && two.heldItems().isEmpty();
    }

    private boolean bothDocksUnloaded(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity one = dockBeforeUnload;
        StackerCraneBlockEntity two = memberBeforeUnload;
        return one != null && two != null && one.isRemoved() && two.isRemoved()
                && !server.overworld().isLoaded(context.origin()) && !server.overworld().isLoaded(memberDockPos(context));
    }

    private void assertBothReloaded(MinecraftServer server, VisualContext context) {
        if (crane(server, context) == dockBeforeUnload || member(server, context) == memberBeforeUnload)
            throw new VisualTestException("a dock block entity was never unloaded and read again");
        LOGGER.info(PREFIX + "robustness: both docks were unloaded and read from the save again (crane 1 {} holding "
                        + "{}, crane 2 {} holding {})", crane(server, context).craneState().phase(),
                crane(server, context).heldItems().totalCount(), member(server, context).craneState().phase(),
                member(server, context).heldItems().totalCount());
    }

    private void breakMemberDock(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity two = member(server, context);
        if (two.heldItems().isEmpty())
            throw new VisualTestException("crane 2 must carry items when its dock is broken, but its head is empty");
        LOGGER.info(PREFIX + "robustness: breaking the second dock while its crane holds {}",
                two.heldItems().totalCount());
        // dropBlock = false: the dock block itself must not become an item entity in the census; its head drops.
        server.overworld().destroyBlock(memberDockPos(context), false);
    }

    private boolean oneCraneAgain(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controller(server, context);
        return controller.craneCount() == 1 && crane(server, context).membership().isEmpty()
                && !controller.isMembershipDirty();
    }

    private void assertOneCraneSave(MinecraftServer server, VisualContext context) {
        if (crane(server, context).saveWithoutMetadata(server.registryAccess()).contains(CraneMembership.TAG))
            throw new VisualTestException("the first dock still saves a traffic tag after the second dock was broken");
        LOGGER.info(PREFIX + "robustness: PASS the first dock saves what a one-crane dock always saved");
    }

    /**
     * What the broken dock's head dropped, put into crane 1's input the way a player would carry it there. Only item
     * entities near the second dock are touched, and each moves whole or not at all, so the census is unchanged.
     */
    private void gatherDropped(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        IItemHandler input = level.getCapability(Capabilities.ItemHandler.BLOCK, layout(context.origin()).rackPos(INPUT),
                null);
        if (input == null)
            throw new VisualTestException("the warehouse input has no item handler");
        int gathered = 0;
        for (ItemEntity dropped : level.getEntitiesOfClass(ItemEntity.class,
                new AABB(memberDockPos(context)).inflate(CENSUS_MARGIN))) {
            ItemStack stack = dropped.getItem();
            if (!ItemHandlerHelper.insertItem(input, stack.copy(), true).isEmpty())
                continue;
            ItemHandlerHelper.insertItem(input, stack.copy(), false);
            gathered += stack.getCount();
            dropped.discard();
        }
        LOGGER.info(PREFIX + "robustness: put {} dropped items into crane 1's input", gathered);
        census(server, "the dropped items were put into crane 1's input");
    }

    private void startStrandedLeg(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos rack = layout(context.origin()).rackPos(STRANDED_RACK);
        WarehouseInterfaceBlockEntity storage = WareworksBlockEntityTypes.WAREHOUSE_INTERFACE.getNullable(level, rack);
        if (storage == null || !storage.setStoreFilter(strandedFill().getFirst().copyWithCount(1)))
            throw new VisualTestException("the rack at " + rack + " refused the stranded leg's filter");
        refillMember(server, context, strandedFill());
    }

    /** The rail right in front of the second dock, closed or opened with a wrench like a player would. */
    private void wrenchLastRail(MinecraftServer server, VisualContext context, boolean close) {
        ServerLevel level = server.overworld();
        BlockPos pos = context.origin().relative(AISLE, RAILS);
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof WarehouseRailBlock rail))
            throw new VisualTestException("no warehouse rail at " + pos + ", found " + state);
        if (state.getValue(WarehouseRailBlock.CLOSED) == close)
            throw new VisualTestException("the rail at " + pos + " is already " + (close ? "closed" : "open"));
        rail.onWrenched(state, new UseOnContext(level, context.serverPlayer(server), InteractionHand.MAIN_HAND,
                AllItems.WRENCH.asStack(), new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)));
        if (level.getBlockState(pos).getValue(WarehouseRailBlock.CLOSED) != close)
            throw new VisualTestException("the wrench did not " + (close ? "close" : "open") + " the rail at " + pos);
        LOGGER.info(PREFIX + "robustness: the rail at {} is now {}, crane 2 at {}", pos, close ? "closed" : "open",
                member(server, context).craneState().pose());
    }

    private boolean memberStranded(MinecraftServer server, VisualContext context) {
        assertApart(crane(server, context), member(server, context));
        return controller(server, context).craneMembers().stream().anyMatch(CraneMember::stranded);
    }

    private boolean memberRejoined(MinecraftServer server, VisualContext context) {
        List<CraneMember> members = controller(server, context).craneMembers();
        return members.size() == 2 && members.stream().noneMatch(CraneMember::stranded)
                && twoCranesReady(server, context);
    }

    private void removeMemberDock(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity two = member(server, context);
        WarehouseInputBlockEntity input = WareworksBlockEntityTypes.WAREHOUSE_INPUT.getNullable(level,
                memberInputPos(context));
        if (!two.heldItems().isEmpty() || input == null || !input.bufferedItems().isEmpty())
            throw new VisualTestException("the second dock and its input must be empty before they are taken down");
        // dropBlock = false: neither block may become an item entity in the census.
        level.destroyBlock(memberDockPos(context), false);
        level.destroyBlock(memberInputPos(context), false);
        level.setBlockAndUpdate(memberDockPos(context).below(), groundBelowMember);
    }

    /** No two cranes cover one block (ADR-075 I1/I2, as the world sees it). */
    private static void assertApart(StackerCraneBlockEntity one, StackerCraneBlockEntity two) {
        Set<BlockPos> first = standingBlocks(one);
        Set<BlockPos> second = standingBlocks(two);
        if (!Collections.disjoint(first, second))
            throw new VisualTestException("two cranes share a block: " + first + " and " + second);
    }

    private static Set<BlockPos> standingBlocks(StackerCraneBlockEntity crane) {
        WarehouseLayout frame = crane.warehouse();
        CranePose pose = crane.craneState().pose();
        Set<BlockPos> blocks = new HashSet<>();
        for (double x : new double[] {Math.floor(pose.x()), Math.ceil(pose.x())}) {
            Vec3 offset = frame.railOffset(pose.branch(), x);
            blocks.add(frame.dock().offset((int) Math.round(offset.x), 0, (int) Math.round(offset.z)));
        }
        return blocks;
    }

    private static BlockPos memberDockPos(VisualContext context) {
        return context.origin().relative(AISLE, MEMBER_X);
    }

    private static BlockPos memberInputPos(VisualContext context) {
        return memberDockPos(context).relative(layout(context.origin()).sideDirection(MEMBER_INPUT_SIDE));
    }

    private static StackerCraneBlockEntity member(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(server.overworld(),
                memberDockPos(context));
        if (crane == null)
            throw new VisualTestException("the second stacker crane dock at " + memberDockPos(context) + " is gone");
        return crane;
    }

    /** The controller and then the dock are broken while the crane carries items. */
    private void brokenBlocks(VisualScript script) {
        script.server("robustness: refill the input", (server, context) -> refill(server, context, thirdFill()))
                .serverUntil("robustness: wait until the crane carries items", this::craneCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: break the controller while the crane carries items", this::breakController)
                .waitTicks(BROKEN_OBSERVE_TICKS)
                .server("robustness: census after the controller was broken mid job",
                        (server, context) -> census(server, "the controller broken while the crane carried items"))
                .serverUntil("robustness: wait until the crane finished its job without a controller",
                        this::craneIdleAndEmpty, JOB_TIMEOUT_TICKS)
                .server("robustness: place a controller again", this::placeController)
                .serverUntil("robustness: wait until the new controller adopted the aisle", this::sceneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server("robustness: refill the input once more",
                        (server, context) -> refill(server, context, fourthFill()))
                .serverUntil("robustness: wait until the crane carries items", this::craneCarries, JOB_TIMEOUT_TICKS)
                .server("robustness: break the dock while the crane carries items", this::breakDock)
                .waitTicks(DROP_SETTLE_TICKS)
                .server("robustness: census after the dock was broken mid job",
                        (server, context) -> census(server, "the dock broken while the crane carried items"));
    }

    // --- building (server thread) --------------------------------------------------------------------------------

    private void placeMotor(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = new BlockPos(BUILD_X, level.getHeight(Heightmap.Types.WORLD_SURFACE, BUILD_X, BUILD_Z), BUILD_Z);
        context.setOrigin(dock);
        censusBox = layout(dock).bounds().inflate(CENSUS_MARGIN);
        for (BlockPos pos : BlockPos.betweenClosed(dock.offset(-CLEAR_MARGIN, 0, -CLEAR_MARGIN),
                dock.offset(RAILS + CLEAR_MARGIN, CLEAR_HEIGHT, CLEAR_MARGIN)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(dock.below(),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP));
    }

    private void buildAisle(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        motor(level, dock).generatedSpeed.setValue(0);
        level.setBlockAndUpdate(dock,
                WareworksBlocks.STACKER_CRANE.getDefaultState().setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int x = 1; x <= RAILS; x++)
            level.setBlockAndUpdate(dock.relative(AISLE, x),
                    WareworksBlocks.WAREHOUSE_RAIL.getDefaultState().setValue(WarehouseRailBlock.AXIS, AISLE.getAxis()));
        placeController(server, context);

        BranchLayout layout = layout(dock);
        level.setBlockAndUpdate(layout.rackPos(INPUT), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, layout.sideDirection(INPUT.side()).getOpposite()));
        level.setBlockAndUpdate(layout.rackPos(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, layout.sideDirection(TERMINAL.side()).getOpposite()));
        buildDoor(level, layout);
        buildFeeder(level, layout);
        for (Side side : Side.values()) {
            Direction outward = layout.sideDirection(side);
            for (int x = STORAGE_FIRST_POSITION; x <= RAILS; x++) {
                RackPosition rack = RackPosition.of(x, 0, side);
                BlockPos pos = layout.rackPos(rack);
                if (rack.equals(FLUID_BAY)) {
                    // A fluid bay IS the location too, and it holds no items at all: the fluid half of the census has
                    // a tank to watch from the baseline on, and the store gate has somewhere to send a container.
                    level.setBlockAndUpdate(pos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                            .setValue(FluidBayBlock.FACING, outward));
                    fillFluidBay(level, pos);
                    continue;
                }
                if (rack.equals(BAY)) {
                    // A rack bay IS the storage location: no chest behind it and no interface in front of it, which is
                    // why the storage count below is unchanged. It is filled before the warehouse is ready, exactly as
                    // a player builds a wall of bays first, so the baseline census already holds its load.
                    level.setBlockAndUpdate(pos, WareworksBlocks.RACK_BAY_BRASS.getDefaultState()
                            .setValue(RackBayBlock.FACING, outward));
                    fillBay(level, pos);
                    continue;
                }
                level.setBlockAndUpdate(pos.relative(outward),
                        Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, outward.getOpposite()));
                level.setBlockAndUpdate(pos, WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                        .setValue(WarehouseInterfaceBlock.FACING, outward));
            }
        }
    }

    /**
     * The package door (M27): a requesting warehouse port at {@link #DOOR}, a Create Packager one block further out with
     * its back to the port, and a sign beside the Packager on the side away from the storage locations.
     */
    private static void buildDoor(ServerLevel level, BranchLayout layout) {
        Direction outward = layout.sideDirection(DOOR.side());
        BlockPos port = layout.rackPos(DOOR);
        BlockPos packager = port.relative(outward);
        BlockPos sign = packager.relative(AISLE.getOpposite());
        level.setBlockAndUpdate(port, WareworksBlocks.WAREHOUSE_OUTPUT.getDefaultState()
                .setValue(WarehouseOutputBlock.FACING, outward.getOpposite()));
        level.setBlockAndUpdate(packager, AllBlocks.PACKAGER.getDefaultState().setValue(PackagerBlock.FACING, outward));
        level.setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
        if (!(level.getBlockEntity(sign) instanceof SignBlockEntity board)
                || !board.setText(new SignText().setMessage(0, Component.literal(DOOR_ADDRESS)), true))
            throw new VisualTestException("the sign that names the door at " + sign + " could not be written");
    }

    /**
     * The crafter feeder machine (issue #34): a production station at {@link #FEEDER_STATION}, the feeder behind it facing
     * up, a creative motor beside the feeder against the aisle direction, the vanilla Crafter above the feeder with its
     * output towards the aisle, and a warehouse input at {@link #FEEDER_RETURN} in front of that output.
     */
    private static void buildFeeder(ServerLevel level, BranchLayout layout) {
        Direction outward = layout.sideDirection(FEEDER_STATION.side());
        BlockPos station = layout.rackPos(FEEDER_STATION);
        BlockPos feeder = station.relative(outward);
        BlockPos crafter = feeder.above();
        level.setBlockAndUpdate(station, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, outward.getOpposite()));
        level.setBlockAndUpdate(feeder, WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER.getDefaultState()
                .setValue(WarehouseCrafterFeederBlock.FACING, Direction.UP)
                .setValue(DirectionalAxisKineticBlock.AXIS_ALONG_FIRST_COORDINATE, true));
        level.setBlockAndUpdate(feeder.relative(AISLE.getOpposite()),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, AISLE));
        level.setBlockAndUpdate(crafter, Blocks.CRAFTER.defaultBlockState().setValue(BlockStateProperties.ORIENTATION,
                FrontAndTop.fromFrontAndTop(outward.getOpposite(), Direction.UP)));
        level.setBlockAndUpdate(layout.rackPos(FEEDER_RETURN), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, outward.getOpposite()));
        if (!crafter.equals(layout.rackPos(FEEDER_RETURN).relative(outward)))
            throw new VisualTestException("the Crafter at " + crafter + " is not behind the feeder's input");
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, feeder.relative(AISLE.getOpposite()));
        if (motor == null)
            throw new VisualTestException("the creative motor beside the feeder is missing");
        motor.generatedSpeed.setValue(FEEDER_SLOW_RPM);
    }

    /** Fills the rack bay through its own item capability, the way a funnel or a player's hand would. */
    private void fillBay(ServerLevel level, BlockPos pos) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null)
            throw new VisualTestException("the rack bay at " + pos + " has no item handler");
        ItemStack rest = ItemHandlerHelper.insertItem(handler, new ItemStack(BAY_ITEM, BAY_LOAD), false);
        if (!rest.isEmpty())
            throw new VisualTestException("the rack bay refused " + rest);
    }

    private void placeController(MinecraftServer server, VisualContext context) {
        server.overworld().setBlockAndUpdate(context.origin().relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));
    }

    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        int storage = (RAILS - STORAGE_FIRST_POSITION + 1) * Side.values().length - bayBroken + extraStorage;
        return controller != null && crane != null && controller.status() == ControllerStatus.READY
                && !controller.isMembershipDirty() && controller.pendingSnapshotCount() == 0
                // The input and the one the feeder's Crafter outputs into (issue #34).
                && controller.storageLocations().size() == storage && controller.inputStations().size() == 2
                && controller.productionStations().size() == 1 + extraStations
                // The terminal and the package door (M27).
                && controller.outputStations().size() == 2 && crane.isControllerLinked()
                && crane.aisleLength() == RAILS;
    }

    private void powerOn(MinecraftServer server, VisualContext context) {
        motor(server.overworld(), context.origin()).generatedSpeed.setValue(MOTOR_RPM);
    }

    // --- items and census ------------------------------------------------------------------------------------------

    private void fillAndBaseline(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        fillInput(level, context, firstFill());
        expected = SceneItemCensus.take(level, censusBox);
        expectedFluid = SceneFluidCensus.take(level, censusBox, expected);
        lastStep = "baseline";
        LOGGER.info(PREFIX + "robustness: baseline census {}, fluid {} mB in {}", SceneItemCensus.describe(expected),
                SceneFluidCensus.describe(expectedFluid), censusBox);
    }

    private void refill(MinecraftServer server, VisualContext context, List<ItemStack> stacks) {
        expected = SceneItemCensus.plusAll(expected, stacks);
        fillInput(server.overworld(), context, stacks.stream().map(ItemStack::copy).toList());
    }

    /** Inserts through the input's item capability, like a hopper or funnel would. */
    private void fillInput(ServerLevel level, VisualContext context, List<ItemStack> stacks) {
        BlockPos input = layout(context.origin()).rackPos(INPUT);
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, input, null);
        if (handler == null)
            throw new VisualTestException("the warehouse input at " + input + " has no item handler");
        for (ItemStack stack : stacks) {
            ItemStack rest = ItemHandlerHelper.insertItem(handler, stack, false);
            if (!rest.isEmpty())
                throw new VisualTestException("the warehouse input refused " + rest);
        }
    }

    /**
     * Pre-fills the fluid bay at {@code pos} and dedicates it to its own fluid, so where a filled bucket belongs is
     * decided by the bay's <b>filter</b> rather than by which fluid happened to arrive first.
     */
    private static void fillFluidBay(ServerLevel level, BlockPos pos) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, pos);
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + pos + " has no block entity");
        if (!bay.setStoreFilter(FILLED_BUCKET.toStack(1)))
            throw new VisualTestException("the fluid bay at " + pos + " refused its own filter");
        if (bay.fill(BAY_FLUID.toStack(FLUID_BAY_PREFILL_MB), false) != FLUID_BAY_PREFILL_MB)
            throw new VisualTestException("the fluid bay at " + pos + " refused its pre-fill");
    }

    /**
     * A filled container arrives at the input, counted in <b>both</b> expectations: the item census gains the bucket,
     * and the fluid census gains the lava inside it, because a container is a carrier and not a place of its own. The
     * standing expectation is asserted <b>first</b>, so this never re-baselines over a loss from an earlier phase.
     */
    private void feedFilledBucket(MinecraftServer server, VisualContext context) {
        census(server, "before the filled bucket arrives");
        List<ItemStack> arriving = List.of(FILLED_BUCKET.toStack(1));
        expected = SceneItemCensus.plusAll(expected, arriving);
        expectedFluid = SceneFluidCensus.plus(expectedFluid, BAY_FLUID, FluidType.BUCKET_VOLUME);
        fillInput(server.overworld(), context, arriving.stream().map(ItemStack::copy).toList());
    }

    /** Whether the fluid bay has really drained the bucket the crane brought it. */
    private boolean bayHoldsTheExchange(MinecraftServer server, VisualContext context) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(server.overworld(),
                layout(context.origin()).rackPos(FLUID_BAY));
        return bay != null && bay.millibuckets() >= FLUID_BAY_PREFILL_MB + FluidType.BUCKET_VOLUME;
    }

    private void census(MinecraftServer server, String step) {
        lastStep = step;
        SceneFluidCensus.assertConserved(server.overworld(), censusBox, expected, expectedFluid, step);
    }

    // --- observations and breaking ---------------------------------------------------------------------------------

    /**
     * The scene is back: the dock position is loaded, <b>every chunk the census box touches</b> is loaded (the box is
     * inflated around the aisle and straddles chunk borders, so waiting for the origin's chunk alone would let a
     * census miss a rack wall), and the controller has all its members again.
     */
    private boolean sceneLoaded(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        return level.isLoaded(context.origin()) && SceneItemCensus.isFullyLoaded(level, censusBox)
                && sceneReady(server, context);
    }

    /**
     * The aisle chunk really unloaded: vanilla's unload callback marked the dock's block entity removed and the position
     * no longer counts as loaded. Checking {@code isLoaded} alone would pass while the block entity is still the same
     * live object waiting in the unload queue, and the phase would prove nothing.
     */
    private boolean dockUnloaded(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity before = dockBeforeUnload;
        return before != null && before.isRemoved() && !server.overworld().isLoaded(context.origin());
    }

    /**
     * Writes the terminal preferences of the <b>real</b> player before the save: the order they chose and three
     * counted requests (M24, issue #17, ADR-037).
     * <p>
     * Nothing else in the automated tests can prove this part, because it is the one thing a GameTest server cannot
     * do: quit to the title screen and open the world again. The counts are written through the ordinary store, so
     * what is saved is what a player's clicks would have written.
     */
    private void writeTerminalPreferences(MinecraftServer server, VisualContext context) {
        TerminalPreferences preferences = TerminalPreferences.of(context.serverPlayer(server));
        preferences.clear();
        preferences.setSort(PREFERRED_SORT);
        preferences.usage().record(ItemKey.of(PREFERRED_ITEM));
        preferences.usage().record(ItemKey.of(PREFERRED_ITEM));
        preferences.usage().record(ItemKey.of(SECOND_ITEM));
        LOGGER.info(PREFIX + "robustness: wrote terminal preferences before the save ({})", preferences);
    }

    /** After the rejoin the order and every count must be back, read from the player's own save data. */
    private void assertTerminalPreferences(MinecraftServer server, VisualContext context) {
        TerminalPreferences preferences = TerminalPreferences.of(context.serverPlayer(server));
        if (preferences.sort() != PREFERRED_SORT)
            throw new VisualTestException("the chosen terminal order did not survive the rejoin: " + preferences.sort()
                    + " instead of " + PREFERRED_SORT);
        long preferred = preferences.usage().countFor(ItemKey.of(PREFERRED_ITEM));
        long second = preferences.usage().countFor(ItemKey.of(SECOND_ITEM));
        if (preferred != 2L || second != 1L)
            throw new VisualTestException("the request counts did not survive the rejoin: " + PREFERRED_ITEM + " x"
                    + preferred + ", " + SECOND_ITEM + " x" + second + " (expected x2 and x1)");
        LOGGER.info(PREFIX + "robustness: PASS the terminal order {} and both request counts came back after the "
                + "rejoin ({})", preferences.sort(), preferences);
    }

    /** After the round trip the dock must be a new block entity, read from the save rather than kept in memory. */
    private void assertDockWasReloaded(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity now = crane(server, context);
        if (now == dockBeforeUnload)
            throw new VisualTestException("the dock block entity was never unloaded and read again");
        LOGGER.info(PREFIX + "robustness: the dock was unloaded and read from the save again (phase {}, holding {})",
                now.craneState().phase(), now.heldItems().totalCount());
    }

    /** Game time at which the camera left in the chunk hold phase. */
    private volatile long holdAwaySince;
    /** Whether the chunk hold phase saw its job finish with the dock still the same block entity. */
    private volatile boolean holdJobDone;
    /** Whether the chunk hold phase saw the job still running {@link #UNLOADED_TICKS} after the camera left. */
    private volatile boolean holdOutlastedUnload;

    /**
     * The chunk hold phase's watch, on every tick from the moment the camera left: while the job runs the dock must stay
     * the same block entity, and in the first tick the crane is idle with the input empty the dock is checked once more
     * and the census taken, <b>in that tick</b>, before the idle aisle can release its chunks. It ends once that happened. A
     * fixed wait followed by the check raced the release on a slow server: a job of one stack can finish and the idle
     * aisle let go of its chunks before the wait was over.
     * <p>
     * The hold only counts as proved if the job was <b>still running</b> {@link #UNLOADED_TICKS} after the camera left
     * (an unheld aisle unloads within a few ticks, see the round-trip phases): a job that finishes earlier would have
     * kept the same dock without any hold, so the run fails instead of passing a vacuous phase.
     */
    private boolean holdWatch(MinecraftServer server, VisualContext context) {
        long away = server.overworld().getGameTime() - holdAwaySince;
        if (!holdJobDone) {
            if (dockBeforeUnload.isRemoved())
                throw new VisualTestException("the aisle did not hold its chunks: the dock block entity was unloaded "
                        + "while its job ran with nobody near it");
            if (!holdOutlastedUnload && away >= UNLOADED_TICKS) {
                holdOutlastedUnload = true;
                LOGGER.info(PREFIX + "robustness: the crane still works {} ticks after the camera left (game time {}); "
                        + "the dock is the same block entity, so the aisle holds its chunks", away,
                        server.overworld().getGameTime());
            }
            if (craneIdleAndInputEmpty(server, context)) {
                if (!holdOutlastedUnload)
                    throw new VisualTestException("the chunk hold phase proves nothing: the job finished " + away
                            + " ticks after the camera left, before an unheld aisle would have unloaded ("
                            + UNLOADED_TICKS + " ticks); give chunkHoldFill() more items");
                assertDockStayedLoaded(server, context);
                census(server, "a job that finished while nobody was near the aisle");
                holdJobDone = true;
            }
        }
        return holdJobDone;
    }

    /**
     * The whole aisle held and released its chunks while nobody was there: the dock's block entity is the <b>same</b>
     * instance it was before the camera left, so its chunk never unloaded (M19, issue #10).
     */
    private void assertDockStayedLoaded(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity now = crane(server, context);
        if (now != dockBeforeUnload || now.isRemoved())
            throw new VisualTestException("the aisle did not hold its chunks: the dock block entity was unloaded and read "
                    + "again while nobody was near it");
        LOGGER.info(PREFIX + "robustness: the job finished with nobody near the aisle; the dock is the same block entity "
                + "and the aisle holds {} chunk(s)", heldChunks(server, context));
    }

    private boolean aisleHoldsChunks(MinecraftServer server, VisualContext context) {
        return heldChunks(server, context) > 0;
    }

    private boolean aisleReleasedChunks(MinecraftServer server, VisualContext context) {
        return heldChunks(server, context) == 0;
    }

    private static int heldChunks(MinecraftServer server, VisualContext context) {
        return AisleChunkTickets.heldChunkCount(server.overworld(), controllerPos(context));
    }

    /**
     * Chunk loading is a server config value, and the harness changes it in memory exactly as a GameTest override does
     * ({@code ModConfigSpec.ConfigValue#set} plus {@code clearCache}): no file is written and no config event fires, so
     * {@code wareworks-server.toml} is left as the player has it.
     */
    private static void setChunkLoading(int aisles) {
        WareworksConfig.SERVER.maxTicketedAislesPerLevel.set(aisles);
        WareworksConfig.SERVER.maxTicketedAislesPerLevel.clearCache();
    }

    private boolean craneCarries(MinecraftServer server, VisualContext context) {
        return crane(server, context).heldItems().totalCount() > 0;
    }

    private boolean craneIdleAndEmpty(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.craneState().phase() == CranePhase.IDLE && crane.currentJob().isEmpty()
                && crane.heldItems().isEmpty();
    }

    private boolean craneIdleAndInputEmpty(MinecraftServer server, VisualContext context) {
        if (!craneIdleAndEmpty(server, context))
            return false;
        WarehouseInputBlockEntity input = WareworksBlockEntityTypes.WAREHOUSE_INPUT.getNullable(server.overworld(),
                layout(context.origin()).rackPos(INPUT));
        return input != null && input.bufferedItems().isEmpty();
    }

    private void breakController(MinecraftServer server, VisualContext context) {
        requireCarrying(server, context, "the controller");
        // dropBlock = false: the controller block itself must not become an item entity in the census.
        server.overworld().destroyBlock(context.origin().relative(AISLE.getOpposite()), false);
    }

    private void breakDock(MinecraftServer server, VisualContext context) {
        requireCarrying(server, context, "the dock");
        server.overworld().destroyBlock(context.origin(), false);
    }

    /**
     * Breaks the full rack bay while the crane carries items. {@code dropBlock = false}, so the bay <b>block</b> never
     * becomes an item entity in the census; its <b>contents</b> leave all the same, as one pallet, because that is
     * {@code RackBayBlockEntity#destroy}'s job and not the loot table's.
     */
    private void breakBay(MinecraftServer server, VisualContext context) {
        requireCarrying(server, context, "a full rack bay");
        ServerLevel level = server.overworld();
        BlockPos bay = layout(context.origin()).rackPos(BAY);
        RackBayBlockEntity be = WareworksBlockEntityTypes.RACK_BAY.getNullable(level, bay);
        if (be == null || be.storedCount() <= 0)
            throw new VisualTestException("the rack bay at " + bay + " must hold goods when it is broken");
        // Read before the break, not the number it was filled with: the crane has been storing into this bay since
        // the phase started, which is exactly the situation the step is about.
        int load = be.storedCount();
        LOGGER.info(PREFIX + "robustness: breaking a rack bay holding {} x {}", load,
                be.storedKey().map(Object::toString).orElse("nothing"));
        level.destroyBlock(bay, false);
        bayBroken = 1;
        List<PalletEntity> pallets = level.getEntitiesOfClass(PalletEntity.class, censusBox);
        long carried = pallets.stream().mapToLong(PalletEntity::carriedCount).sum();
        LOGGER.info(PREFIX + "robustness: the broken bay left {} pallet(s) carrying {} items in total", pallets.size(),
                carried);
        if (pallets.size() != 1 || carried != load)
            throw new VisualTestException("a broken rack bay must leave exactly one pallet with its whole load, found "
                    + pallets.size() + " pallet(s) carrying " + carried + " instead of " + load);
    }

    private void requireCarrying(MinecraftServer server, VisualContext context, String what) {
        StackerCraneBlockEntity crane = crane(server, context);
        if (crane.heldItems().isEmpty())
            throw new VisualTestException("the crane must carry items when " + what + " is broken, but its head is empty");
        LOGGER.info(PREFIX + "robustness: breaking {} while the crane holds {}", what,
                crane.heldItems().totalCount());
    }

    // --- the craft fetch (issue #24, slice 2) ------------------------------------------------------------------------

    /**
     * The player presses Fetch for {@value #FETCH_CRAFTS} crafting tables and walks away. The camera player has no
     * interaction range of its own, so it is put on top of the terminal first: within the four blocks every player
     * gets on top of their range ({@code Container#stillValidBlockEntity}), which is the reach the terminal checks. The
     * Fetch goes through the menu's payload entry, exactly as the screen's packet arrives, and the screen is closed
     * again in the same tick: the order has to run on with nobody at the terminal.
     */
    private void startCraftFetch(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        if (terminal.hasCraftOrder() || !terminal.bufferedItems().keys().isEmpty())
            throw new VisualTestException("the terminal must have an empty buffer and no craft order before the fetch, "
                    + "but holds " + terminal.bufferedItems().keys() + " and " + terminal.craftOrderState());
        long stocked = controller(server, context).stockIndex().count(PLANK);
        if (stocked != PLANK_STOCK)
            throw new VisualTestException("the racks hold " + stocked + " planks instead of " + PLANK_STOCK);
        int carry = InventoryGrabber.carryLimitFor(PLANK);
        if (FETCH_PLANKS <= (long) (FETCH_MIN_TRIPS - 1) * carry)
            throw new VisualTestException("a fetch of " + FETCH_PLANKS + " planks takes fewer than " + FETCH_MIN_TRIPS
                    + " crane trips of " + carry + ", so it cannot be interrupted twice; this phase assumes the "
                    + "shipped grabber limits");

        ServerPlayer player = context.serverPlayer(server);
        BlockPos at = layout(context.origin()).rackPos(TERMINAL);
        teleport(server, context, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
        if (!terminal.openScreen(player) || !(player.containerMenu instanceof WarehouseTerminalMenu menu))
            throw new VisualTestException("the terminal screen could not be opened for the camera player");
        Optional<TerminalCraftOutcome> answer = WarehouseTerminalMenu.submitCraftOrder(player,
                TerminalCraftOrderPayload.fetch(menu.containerId, TABLE_GRID, Optional.empty(), FETCH_CRAFTS, 0L,
                        false));
        player.closeContainer();
        moveToBuildSite(server, context);

        TerminalCraftOutcome outcome = answer.orElseThrow(
                () -> new VisualTestException("the terminal menu dropped the Fetch for " + FETCH_CRAFTS + " tables"));
        if (outcome.result() != TerminalCraftResult.STARTED || outcome.crafted() != FETCH_CRAFTS
                || !outcome.about().equals(Optional.of(TABLE)))
            throw new VisualTestException("Fetch x" + FETCH_CRAFTS + " for crafting tables answered " + outcome
                    + " instead of STARTED x" + FETCH_CRAFTS);
        TerminalCraftOrderState state = terminal.craftOrderState();
        if (!state.isOpen() || state.crafts() != FETCH_CRAFTS || state.wanted() != FETCH_PLANKS
                || !state.cells().equals(TABLE_GRID))
            throw new VisualTestException("the started craft order is not the fetch that was asked for: " + state);
        LOGGER.info(PREFIX + "robustness: the craft fetch started: {} planks for {} crafting tables, {} per crane "
                + "trip; the player left the terminal", state.wanted(), state.crafts(), carry);
    }

    /** The crane holds planks of the craft order. Fails once the order is no longer open: the moment has passed. */
    private boolean craneCarriesForFetch(MinecraftServer server, VisualContext context) {
        requireFetchOpen(server, context, "before the crane was seen carrying planks for it");
        return crane(server, context).heldItems().count(PLANK) > 0;
    }

    /**
     * Whether the dock, the terminal and the controller have all really been unloaded: each block entity was marked
     * removed by its chunk's unload and its position no longer counts as loaded. The controller stands in another chunk
     * than the terminal, and the order needs both — the terminal saves the order, the controller the requests it made.
     */
    private boolean fetchUnloaded(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminalBeforeUnload;
        WarehouseControllerBlockEntity controller = controllerBeforeUnload;
        ServerLevel level = server.overworld();
        return dockUnloaded(server, context) && terminal != null && terminal.isRemoved()
                && !level.isLoaded(terminal.getBlockPos()) && controller != null && controller.isRemoved()
                && !level.isLoaded(controller.getBlockPos());
    }

    /**
     * The terminal's craft order after an interruption is the one {@link #fetchBefore} describes: still open, for the
     * same grid, crafts and amount, and with nothing that had been delivered forgotten. Deliveries may have gone on in
     * the ticks since the aisle came back, so {@code delivered} may only have grown.
     */
    private void assertFetchCameBack(MinecraftServer server, VisualContext context, String after) {
        TerminalCraftOrderState before = fetchBefore;
        TerminalCraftOrderState now = terminal(server, context).craftOrderState();
        if (!before.isOpen())
            throw new VisualTestException("the craft fetch was no longer open before " + after + ": " + before);
        if (!now.isOpen())
            throw new VisualTestException("the craft fetch did not come back open after " + after + ": " + now);
        if (now.state() != ListOrderState.RUNNING)
            throw new VisualTestException("the craft fetch came back " + now.state() + " instead of RUNNING after "
                    + after);
        if (!now.cells().equals(before.cells()) || !now.cells().equals(TABLE_GRID) || now.crafts() != before.crafts()
                || now.wanted() != before.wanted() || now.wanted() != FETCH_PLANKS)
            throw new VisualTestException("the craft fetch came back as another order after " + after + ": " + now
                    + " instead of " + before);
        if (now.delivered() < before.delivered())
            throw new VisualTestException("the craft fetch forgot delivered planks across " + after + ": "
                    + now.delivered() + " after, " + before.delivered() + " before");
        LOGGER.info(PREFIX + "robustness: PASS the craft fetch came back after {}: {} of {} planks delivered ({} "
                + "before), {} on the way", after, now.delivered(), now.wanted(), before.delivered(), now.inFlight());
    }

    /**
     * The crane carries planks of a trip <b>after</b> the one the chunk unload cut: that one has arrived and been
     * credited, so the save that follows cuts a different trip.
     */
    private boolean craneCarriesLaterTrip(MinecraftServer server, VisualContext context) {
        TerminalCraftOrderState state = requireFetchOpen(server, context,
                "before a later trip could be cut by the save");
        return state.delivered() > fetchBefore.delivered() && crane(server, context).heldItems().count(PLANK) > 0;
    }

    /**
     * Right before the save: the order is open, the crane carries planks for it, and the order still needs more than
     * those — so after the rejoin it has to go on with requests read back from disk, not only finish a trip.
     *
     * @return the order as it stands when the world is saved
     */
    private TerminalCraftOrderState requireTripsLeft(MinecraftServer server, VisualContext context) {
        TerminalCraftOrderState state = requireFetchOpen(server, context, "before the save");
        int held = crane(server, context).heldItems().count(PLANK);
        if (held <= 0 || state.outstanding() <= held)
            throw new VisualTestException("the save would not interrupt the craft fetch: the crane holds " + held
                    + " planks and the order still misses " + state.outstanding());
        LOGGER.info(PREFIX + "robustness: saving while the crane carries {} planks of the craft fetch ({} of {} "
                + "delivered)", held, state.delivered(), state.wanted());
        return state;
    }

    /**
     * The craft fetch has finished and the crane has come to rest. Fails at once if the order is gone or stopped to
     * wait for a player: nothing in this phase asks a question or parks it, so either would be a lost order.
     */
    private boolean craftFetchDone(MinecraftServer server, VisualContext context) {
        TerminalCraftOrderState state = terminal(server, context).craftOrderState();
        if (!state.active())
            throw new VisualTestException("the craft fetch is gone from the terminal");
        if (state.waitsForPlayer())
            throw new VisualTestException("the craft fetch stopped to wait for a player: " + state);
        return !state.isOpen() && craneIdleAndEmpty(server, context);
    }

    /**
     * The order is done with every plank it wanted, the buffer holds exactly those and nothing else, no request to the
     * terminal is left, and the racks kept the rest of the stock.
     */
    private void assertFetchDelivered(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        TerminalCraftOrderState state = terminal.craftOrderState();
        if (state.state() != ListOrderState.DONE || state.delivered() != FETCH_PLANKS || state.wanted() != FETCH_PLANKS)
            throw new VisualTestException("the craft fetch did not finish with every plank: " + state);
        long buffered = terminal.bufferedItems().count(PLANK);
        if (buffered != FETCH_PLANKS || !terminal.bufferedItems().keys().equals(Set.of(PLANK)))
            throw new VisualTestException("the terminal's buffer holds " + buffered + " planks and "
                    + terminal.bufferedItems().keys() + " instead of exactly " + FETCH_PLANKS + " planks");
        WarehouseControllerBlockEntity controller = controller(server, context);
        if (!controller.requestsFor(terminal.getBlockPos()).isEmpty())
            throw new VisualTestException("requests to the terminal are left after the craft fetch: "
                    + controller.requestsFor(terminal.getBlockPos()));
        long left = controller.stockIndex().count(PLANK);
        if (left != PLANK_STOCK - FETCH_PLANKS)
            throw new VisualTestException("the racks hold " + left + " planks after the craft fetch instead of "
                    + (PLANK_STOCK - FETCH_PLANKS));
        LOGGER.info(PREFIX + "robustness: PASS the craft fetch ended DONE with exactly {} planks in the buffer, no "
                + "request left and {} planks in the racks", buffered, left);
    }

    /** The terminal's craft order, which has to be open; fails naming {@code moment} otherwise. */
    private TerminalCraftOrderState requireFetchOpen(MinecraftServer server, VisualContext context, String moment) {
        TerminalCraftOrderState state = terminal(server, context).craftOrderState();
        if (!state.isOpen())
            throw new VisualTestException("the craft fetch ended (" + state.state() + ", " + state.delivered() + " of "
                    + state.wanted() + " planks delivered) " + moment);
        return state;
    }

    // --- the door order (M27, issue #18) -----------------------------------------------------------------------------

    /**
     * The player clicks {@value #DOOR_ORDER} items to the package door at the terminal and walks away. The screen's own
     * door rows must name the door, ready and under its sign, before the click — they are what the player chooses from
     * — and the click goes through the menu's payload entry with the door's position and nothing else, as the screen's
     * packet arrives. The screen is closed again in the same tick: the order has to run on with nobody at the terminal.
     */
    private void startDoorOrder(MinecraftServer server, VisualContext context) {
        WarehouseTerminalBlockEntity terminal = terminal(server, context);
        WarehouseControllerBlockEntity controller = controller(server, context);
        BlockPos door = doorPos(context);
        long stocked = controller.stockIndex().count(DOOR_ITEM);
        if (stocked != DOOR_ORDER || !controller.requestsFor(door).isEmpty())
            throw new VisualTestException("the racks must hold " + DOOR_ORDER + " " + DOOR_ITEM + " and nothing may be on "
                    + "its way to the door before the order, but they hold " + stocked + " and the door waits for "
                    + controller.requestsFor(door));
        int carry = InventoryGrabber.carryLimitFor(DOOR_ITEM);
        if (DOOR_ORDER <= 2 * carry)
            throw new VisualTestException("an order of " + DOOR_ORDER + " takes fewer than three crane trips of " + carry
                    + ", so it cannot be interrupted twice; this phase assumes the shipped grabber limits");

        ServerPlayer player = context.serverPlayer(server);
        BlockPos at = layout(context.origin()).rackPos(TERMINAL);
        teleport(server, context, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
        if (!terminal.openScreen(player) || !(player.containerMenu instanceof WarehouseTerminalMenu menu))
            throw new VisualTestException("the terminal screen could not be opened for the camera player");
        TerminalDoors rows = terminal.doorRows();
        Optional<TerminalRequestOutcome> answer = WarehouseTerminalMenu.submitRequest(player, menu.containerId,
                DOOR_ITEM, DOOR_ORDER, RequestAcknowledgement.NONE, Optional.of(door));
        player.closeContainer();
        moveToBuildSite(server, context);

        if (rows.rows().size() != 1)
            throw new VisualTestException("the terminal lists " + rows + " instead of the one package door");
        TerminalDoorRow row = rows.rows().getFirst();
        if (!row.pos().equals(door) || row.state() != DoorState.READY || !row.label().equals(DOOR_ADDRESS))
            throw new VisualTestException("the door row is " + row + " instead of a ready door named " + DOOR_ADDRESS);
        TerminalRequestOutcome outcome = answer.orElseThrow(
                () -> new VisualTestException("the terminal menu dropped the click to the door"));
        RequestResult result = outcome.result().orElseThrow(
                () -> new VisualTestException("the click to the door asked a question: " + outcome.question()));
        if (!result.isAccepted() || result.granted() != DOOR_ORDER || !outcome.door().equals(Optional.of(door)))
            throw new VisualTestException("the click to the door answered " + result + " for " + outcome.door()
                    + " instead of " + DOOR_ORDER + " for " + door);
        LOGGER.info(PREFIX + "robustness: the door order started: {} x {} to the door '{}' at {} ({}), {} per crane "
                + "trip; the player left the terminal", DOOR_ORDER, DOOR_ITEM, row.label(), door, row.rackAddress(),
                carry);
    }

    /** The crane carries goods of the door order to the door. Fails once the order is no longer open. */
    private boolean craneCarriesToTheDoor(MinecraftServer server, VisualContext context) {
        requireDoorOrderOpen(server, context, "before the crane was seen carrying goods for it");
        StackerCraneBlockEntity crane = crane(server, context);
        return crane.heldItems().count(DOOR_ITEM) > 0
                && crane.currentJob().map(job -> job.target().equals(DOOR)).orElse(false);
    }

    /** The crane carries a trip <b>after</b> the one the chunk unload cut, so the save cuts a different one. */
    private boolean craneCarriesLaterDoorTrip(MinecraftServer server, VisualContext context) {
        RetrievalRequest<ItemKey, BlockPos> request = requireDoorOrderOpen(server, context,
                "before a later trip could be cut by the save");
        return request.delivered() > doorDeliveredBefore && craneCarriesToTheDoor(server, context);
    }

    /** Dock and controller were really unloaded, and so was the door: the whole order is on disk. */
    private boolean doorOrderUnloaded(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controllerBeforeUnload;
        ServerLevel level = server.overworld();
        return dockUnloaded(server, context) && controller != null && controller.isRemoved()
                && !level.isLoaded(controller.getBlockPos()) && !level.isLoaded(doorPos(context));
    }

    /**
     * After an interruption the request to the door is the one that was saved: still open for the whole order, with
     * nothing delivered forgotten, and every item it counts as delivered really in the door's port — and none of it in
     * the terminal.
     * <p>
     * Or the order is already done (issue #41): the world runs from the moment the player is back, and after the rejoin
     * the crane only has its trip in hand and one more to carry, which on a quick restart of the power train fits into
     * the ticks before this check. A finished order has no request left, so it counts as having come back only when the
     * door's port holds the whole of it, the crane none and the terminal none: an order lost on the way leaves at most
     * the trips before it in the port.
     */
    private void assertDoorOrderCameBack(MinecraftServer server, VisualContext context, String after) {
        if (controller(server, context).requestsFor(doorPos(context)).isEmpty()) {
            long inPort = port(server, context).bufferedItems().count(DOOR_ITEM);
            int held = crane(server, context).heldItems().count(DOOR_ITEM);
            long inTerminal = terminal(server, context).bufferedItems().count(DOOR_ITEM);
            if (inPort != DOOR_ORDER || held != 0 || inTerminal != 0)
                throw new VisualTestException("the door order is gone after " + after + " although the door's port "
                        + "holds " + inPort + " of " + DOOR_ORDER + " (" + doorDeliveredBefore + " before), the crane "
                        + held + " and the terminal " + inTerminal);
            LOGGER.info(PREFIX + "robustness: PASS the door order came back after {} and finished already: {} of {} "
                    + "in the door ({} before)", after, inPort, DOOR_ORDER, doorDeliveredBefore);
            return;
        }
        RetrievalRequest<ItemKey, BlockPos> request = requireDoorOrderOpen(server, context, "after " + after);
        if (request.requested() != DOOR_ORDER || request.delivered() < doorDeliveredBefore)
            throw new VisualTestException("the door order came back as " + request + " after " + after + ", with "
                    + doorDeliveredBefore + " delivered before");
        long inPort = port(server, context).bufferedItems().count(DOOR_ITEM);
        if (inPort != request.delivered())
            throw new VisualTestException("the door's port holds " + inPort + " but the request counts "
                    + request.delivered() + " as delivered after " + after);
        if (terminal(server, context).bufferedItems().count(DOOR_ITEM) != 0)
            throw new VisualTestException("goods ordered to the door reached the terminal");
        LOGGER.info(PREFIX + "robustness: PASS the door order came back after {}: {} of {} delivered into the door "
                + "({} before)", after, request.delivered(), request.requested(), doorDeliveredBefore);
    }

    /**
     * Right before the save: the crane carries goods to the door, and the order still needs more than those, so after
     * the rejoin it has to go on with a request read back from disk, not only finish a trip.
     *
     * @return what the order had delivered when the world was saved
     */
    private int requireDoorTripsLeft(MinecraftServer server, VisualContext context) {
        RetrievalRequest<ItemKey, BlockPos> request = requireDoorOrderOpen(server, context, "before the save");
        int held = crane(server, context).heldItems().count(DOOR_ITEM);
        if (held <= 0 || request.remaining() <= held)
            throw new VisualTestException("the save would not interrupt the door order: the crane holds " + held
                    + " and the order still waits for " + request.remaining());
        LOGGER.info(PREFIX + "robustness: saving while the crane carries {} to the door ({} of {} delivered)", held,
                request.delivered(), request.requested());
        return request.delivered();
    }

    /** No request to the door is left and the crane has come to rest. */
    private boolean doorOrderDone(MinecraftServer server, VisualContext context) {
        return controller(server, context).requestsFor(doorPos(context)).isEmpty() && craneIdleAndEmpty(server, context);
    }

    /** The door's port holds exactly the order and nothing else, the terminal none of it and the racks none either. */
    private void assertDoorDelivered(MinecraftServer server, VisualContext context) {
        WarehouseOutputBlockEntity port = port(server, context);
        long inPort = port.bufferedItems().count(DOOR_ITEM);
        if (inPort != DOOR_ORDER || !port.bufferedItems().keys().equals(Set.of(DOOR_ITEM)))
            throw new VisualTestException("the door's port holds " + inPort + " " + DOOR_ITEM + " and "
                    + port.bufferedItems().keys() + " instead of exactly " + DOOR_ORDER);
        if (terminal(server, context).bufferedItems().count(DOOR_ITEM) != 0)
            throw new VisualTestException("goods ordered to the door reached the terminal");
        long left = controller(server, context).stockIndex().count(DOOR_ITEM);
        if (left != 0)
            throw new VisualTestException("the racks still hold " + left + " " + DOOR_ITEM + " after the door order");
        LOGGER.info(PREFIX + "robustness: PASS the door order ended with exactly {} in the door's port, none in the "
                + "terminal and none in the racks", inPort);
    }

    /** The one open request to the door; fails naming {@code moment} when there is none, or more than one. */
    private RetrievalRequest<ItemKey, BlockPos> requireDoorOrderOpen(MinecraftServer server, VisualContext context,
            String moment) {
        List<RetrievalRequest<ItemKey, BlockPos>> requests = controller(server, context).requestsFor(doorPos(context));
        if (requests.size() != 1 || !requests.getFirst().key().equals(DOOR_ITEM))
            throw new VisualTestException("the door order is not the one open request to the door " + moment + ": "
                    + requests);
        return requests.getFirst();
    }

    private static BlockPos doorPos(VisualContext context) {
        return layout(context.origin()).rackPos(DOOR);
    }

    private static WarehouseOutputBlockEntity port(MinecraftServer server, VisualContext context) {
        WarehouseOutputBlockEntity port = WareworksBlockEntityTypes.WAREHOUSE_OUTPUT.getNullable(server.overworld(),
                doorPos(context));
        if (port == null)
            throw new VisualTestException("the package door's port at " + doorPos(context) + " is gone");
        return port;
    }

    // --- helpers -----------------------------------------------------------------------------------------------------

    private static WarehouseTerminalBlockEntity terminal(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(TERMINAL);
        WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL
                .getNullable(server.overworld(), pos);
        if (terminal == null)
            throw new VisualTestException("the warehouse terminal at " + pos + " is gone");
        return terminal;
    }

    private static WarehouseControllerBlockEntity controller(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER
                .getNullable(server.overworld(), controllerPos(context));
        if (controller == null)
            throw new VisualTestException("the warehouse controller at " + controllerPos(context) + " is gone");
        return controller;
    }

    // --- the crafter feeder (issue #34) ------------------------------------------------------------------------

    /** Writes the torch pattern into the feeder's station and orders {@value #FEEDER_RUNS} runs to the terminal. */
    private void startFeederOrder(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = feederStation(server, context);
        if (!station.setPatternEntry(0, TOP_LEFT, FEEDER_COAL, 1)
                || !station.setPatternEntry(0, MIDDLE_LEFT, FEEDER_STICK, 1)
                || !station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, FEEDER_TORCH, TORCHES_PER_RUN))
            throw new VisualTestException("the torch pattern could not be written into the station");
        orderFeederTorches(server, context);
    }

    /**
     * Orders {@value #FEEDER_RUNS} runs of the torch pattern the feeder's station already holds to the terminal (the
     * second torch order, package mode's drained order, where the pattern from the feeder phase is still written).
     */
    private void orderFeederTorches(MinecraftServer server, VisualContext context) {
        WarehouseProductionBlockEntity station = feederStation(server, context);
        if (station.crafterCheck(0).check() != CrafterPatternCheck.VALID)
            throw new VisualTestException("the torch pattern is not checked as a recipe: " + station.crafterCheck(0));
        if (!feeder(server, context).running())
            throw new VisualTestException("the feeder has no rotation");
        WarehouseControllerBlockEntity controller = controller(server, context);
        RequestResult result = controller.request(terminal(server, context).getBlockPos(), FEEDER_TORCH,
                FEEDER_RUNS * TORCHES_PER_RUN);
        if (!result.isAccepted() || result.producing() != FEEDER_RUNS * TORCHES_PER_RUN)
            throw new VisualTestException("the torch order was not produced in full: " + result);
        feederOrder = controller.productionOrders().stream()
                .filter(order -> order.isOpen() && order.result().equals(FEEDER_TORCH)).map(ProductionOrder::id)
                .findFirst().orElseThrow(() -> new VisualTestException("no production order for the torches"));
        feederCrafted = 0;
        LOGGER.info(PREFIX + "robustness: ordered {} torches through the crafter feeder (order {})",
                FEEDER_RUNS * TORCHES_PER_RUN, feederOrder);
    }

    /** The feeder serves the order and has laid all of it: nothing is left to lay and a batch lies in the Crafter. */
    private boolean feederLaid(MinecraftServer server, VisualContext context) {
        WarehouseCrafterFeederBlockEntity feeder = feeder(server, context);
        return feeder.feedOrder().isPresent() && feeder.runsToLay() == 0
                && crafterBlock(server, context).getItem(TOP_LEFT).getCount() > 0;
    }

    /**
     * Requires the feeder to serve the order, whole torch runs in the Crafter's grid, slots 0 and 3 open and the other
     * seven locked; fails naming {@code moment} otherwise.
     */
    private void requireFeederBatch(MinecraftServer server, VisualContext context, String moment) {
        WarehouseCrafterFeederBlockEntity feeder = feeder(server, context);
        if (!feeder.feedOrder().equals(Optional.of(feederOrder)))
            throw new VisualTestException("the feeder serves " + feeder.feedOrder() + " instead of " + feederOrder
                    + " " + moment);
        CrafterBlockEntity crafter = crafterBlock(server, context);
        ItemStack coal = crafter.getItem(TOP_LEFT);
        ItemStack sticks = crafter.getItem(MIDDLE_LEFT);
        if (!FEEDER_COAL.matches(coal) || !FEEDER_STICK.matches(sticks) || coal.getCount() != sticks.getCount())
            throw new VisualTestException("no batch of whole torch runs lies in the Crafter " + moment + ": " + coal
                    + ", " + sticks);
        for (int slot = 0; slot < 9; slot++) {
            boolean used = slot == TOP_LEFT || slot == MIDDLE_LEFT;
            if (crafter.isSlotDisabled(slot) == used)
                throw new VisualTestException("Crafter slot " + slot + " is " + (used ? "locked" : "open") + " "
                        + moment);
        }
        LOGGER.info(PREFIX + "robustness: PASS {}: the feeder serves the order, {} runs lie in the Crafter, the seven "
                + "unused slots are locked ({} runs to lay, status {})", moment, coal.getCount(), feeder.runsToLay(),
                feeder.status());
    }

    /** The dock and the feeder were really unloaded ({@link #dockUnloaded}). */
    private boolean feederUnloaded(MinecraftServer server, VisualContext context) {
        WarehouseCrafterFeederBlockEntity feeder = feederBeforeUnload;
        return dockUnloaded(server, context) && feeder != null && feeder.isRemoved()
                && !server.overworld().isLoaded(feeder.getBlockPos());
    }

    private boolean feederOrderDone(MinecraftServer server, VisualContext context) {
        Optional<ProductionOrder<ItemKey, RackPosition>> order = controller(server, context)
                .productionOrder(feederOrder);
        WarehouseCrafterFeederBlockEntity feeder = feeder(server, context);
        return order.isPresent() && order.get().state() == ProductionOrderState.COMPLETE
                && feeder.feedOrder().isEmpty() && feeder.status() == FeederStatus.IDLE
                && controller(server, context).requestsFor(terminal(server, context).getBlockPos()).isEmpty()
                && craneIdleAndEmpty(server, context);
    }

    private void assertFeederDone(MinecraftServer server, VisualContext context) {
        CrafterBlockEntity crafter = crafterBlock(server, context);
        for (int slot = 0; slot < 9; slot++) {
            if (crafter.isSlotDisabled(slot) || !crafter.getItem(slot).isEmpty())
                throw new VisualTestException("the Crafter's slot " + slot + " was not given back empty");
        }
        long torches = terminal(server, context).bufferedItems().count(FEEDER_TORCH);
        if (torches != (long) FEEDER_RUNS * TORCHES_PER_RUN)
            throw new VisualTestException("the terminal holds " + torches + " torches instead of "
                    + FEEDER_RUNS * TORCHES_PER_RUN);
        int crafted = feederCensus(server, "the feeder order finished after both interruptions");
        if (crafted != FEEDER_RUNS)
            throw new VisualTestException(crafted + " torch crafts on the ledger instead of " + FEEDER_RUNS);
        LOGGER.info(PREFIX + "robustness: PASS the feeder order completed: {} torches in the terminal, {} crafts on the "
                + "ledger, the Crafter has all nine slots back", torches, crafted);
    }

    /**
     * The census on the craft ledger: the torches gained since the last census must be a whole number of runs, at most
     * as many as the order has left, and the expectation moves by exactly that many runs (one coal and one stick fewer,
     * four torches more each) before both censuses are asserted as usual. Returns the crafts accounted for so far.
     */
    private int feederCensus(MinecraftServer server, String step) {
        Map<ItemKey, Long> actual = SceneItemCensus.take(server.overworld(), censusBox);
        long gained = actual.getOrDefault(FEEDER_TORCH, 0L) - expected.getOrDefault(FEEDER_TORCH, 0L);
        if (gained < 0 || gained % TORCHES_PER_RUN != 0 || gained / TORCHES_PER_RUN > FEEDER_RUNS - feederCrafted)
            throw new VisualTestException("robustness FAIL (" + step + "): " + gained
                    + " torches are no whole number of the runs left (" + (FEEDER_RUNS - feederCrafted) + ")");
        int runs = (int) (gained / TORCHES_PER_RUN);
        Map<ItemKey, Long> next = SceneItemCensus.plus(expected, FEEDER_COAL, -runs);
        next = SceneItemCensus.plus(next, FEEDER_STICK, -runs);
        expected = SceneItemCensus.plus(next, FEEDER_TORCH, gained);
        feederCrafted += runs;
        census(server, step + " (" + feederCrafted + " torch crafts on the ledger)");
        return feederCrafted;
    }

    private static WarehouseProductionBlockEntity feederStation(MinecraftServer server, VisualContext context) {
        BlockPos pos = layout(context.origin()).rackPos(FEEDER_STATION);
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION
                .getNullable(server.overworld(), pos);
        if (station == null)
            throw new VisualTestException("the feeder's production station at " + pos + " is gone");
        return station;
    }

    private static BlockPos feederPos(BlockPos dock) {
        BranchLayout layout = layout(dock);
        return layout.rackPos(FEEDER_STATION).relative(layout.sideDirection(FEEDER_STATION.side()));
    }

    private static WarehouseCrafterFeederBlockEntity feeder(MinecraftServer server, VisualContext context) {
        BlockPos pos = feederPos(context.origin());
        WarehouseCrafterFeederBlockEntity feeder = WareworksBlockEntityTypes.WAREHOUSE_CRAFTER_FEEDER
                .getNullable(server.overworld(), pos);
        if (feeder == null)
            throw new VisualTestException("the crafter feeder at " + pos + " is gone");
        return feeder;
    }

    private static CrafterBlockEntity crafterBlock(MinecraftServer server, VisualContext context) {
        BlockPos pos = feederPos(context.origin()).above();
        if (!(server.overworld().getBlockEntity(pos) instanceof CrafterBlockEntity crafter))
            throw new VisualTestException("the Crafter at " + pos + " is gone");
        return crafter;
    }

    private static CreativeMotorBlockEntity feederMotor(ServerLevel level, BlockPos dock) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level,
                feederPos(dock).relative(AISLE.getOpposite()));
        if (motor == null)
            throw new VisualTestException("the creative motor beside the feeder is missing");
        return motor;
    }

    /** Position of the warehouse controller: one block behind the dock, against the aisle direction. */
    private static BlockPos controllerPos(VisualContext context) {
        return context.origin().relative(AISLE.getOpposite());
    }

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static StackerCraneBlockEntity crane(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(server.overworld(),
                context.origin());
        if (crane == null)
            throw new VisualTestException("the stacker crane dock at " + context.origin() + " is gone");
        return crane;
    }

    private static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos dock) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, dock.below());
        if (motor == null)
            throw new VisualTestException("the creative motor below the dock is missing");
        return motor;
    }

    private static void moveToBuildSite(MinecraftServer server, VisualContext context) {
        teleport(server, context, BUILD_X + 0.5, CAMERA_Y, BUILD_Z + 0.5);
    }

    private static void moveAway(MinecraftServer server, VisualContext context) {
        teleport(server, context, AWAY_X + 0.5, CAMERA_Y, AWAY_Z + 0.5);
    }

    private static void teleport(MinecraftServer server, VisualContext context, double x, double y, double z) {
        ServerPlayer player = context.serverPlayer(server);
        player.teleportTo(server.overworld(), x, y, z, player.getYRot(), player.getXRot());
    }

    private static Optional<StackerCraneBlockEntity> clientCrane(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return Optional.empty();
        return level.getBlockEntity(context.origin()) instanceof StackerCraneBlockEntity crane ? Optional.of(crane)
                : Optional.empty();
    }
}
