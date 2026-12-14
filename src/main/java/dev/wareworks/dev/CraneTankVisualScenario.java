package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.processing.basin.BasinBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneGoggleInfo;
import dev.wareworks.content.crane.CraneJobSummary;
import dev.wareworks.content.crane.CraneTank;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnTank;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.crane.head.HeldItems;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionMenuLayout;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.TankFillAnimation;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "cranetank" (issue #70, ADR-093): a production pattern with a fluid cell served by a crane with a
 * <b>Crane Fluid Tank</b>. The crane pumps the water out of a copper Fluid Bay into its tank, carries it to the
 * production station and pours it into the station's tank; a Mechanical Pump on the station's back face and four pipes
 * carry it into a Basin under a Mechanical Mixer, a filtered funnel hands the dirt to the Basin and the Basin's spout
 * pours the mud into a Warehouse Input. No bucket moves anywhere, although the warehouse has empty buckets in stock.
 * <p>
 * Every step a player takes is a real one: the tank is fitted with a real click from its item on the dock
 * ({@link RealClicks}), the pattern (dirt + 250 mB water -> mud) is written with real clicks through {@link ScreenInput}
 * ({@code productionFluidCell}), the order of 8 mud is a click on the terminal's stock cell ({@link TerminalOrder}), and
 * the wrench clicks on the dock are real: refused while the crane carries its pour, then taking the empty tank out.
 * Frozen moments: pumping at the bay, carrying, pouring at the station and the station's machine at work; the dock's
 * and the station's goggles in English and German; a save, quit and rejoin while the tank carries.
 * <p>
 * On <b>every server tick</b> ({@link ServerTickWatch}) the item census plus {@link SceneFluidCensus} (the crane's and
 * the station's tank included) match one ledger: a whole number of crafts away from the baseline, each turning a dirt
 * into a mud and taking 250 mB of water; no {@code FILL} job and no bucket in the crane's head. On <b>every rendered
 * frame</b> ({@link TankFrameWatch}) the fill level the renderer drew ({@link StackerCraneBlockEntity#lastDrawnTank()})
 * must equal {@link TankFillAnimation#shownMb} worked out from the client's synced state.
 * <p>
 * Grep {@code cranetank: ALL CHECKS PASSED in English and German}.
 */
public final class CraneTankVisualScenario implements VisualScenario {
    public static final String NAME = "cranetank";

    private static final String WORLD_FOLDER = "wareworks_visual_cranetank";
    private static final String TAG = NAME + ": ";

    private static final Direction AISLE = Direction.NORTH;
    private static final int RAILS = 6;
    private static final int CRANE_RPM = 128;
    private static final int PUMP_RPM = 128;
    private static final int MIXER_RPM = 256;

    private static final RackPosition BAY = RackPosition.of(1, 0, Side.RIGHT);
    private static final RackPosition STATION = RackPosition.of(5, 2, Side.RIGHT);
    private static final RackPosition INPUT = RackPosition.of(3, 0, Side.RIGHT);
    private static final RackPosition EMPTIES = RackPosition.of(1, 0, Side.LEFT);
    private static final RackPosition DIRT_STORE = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition TERMINAL = RackPosition.of(3, 0, Side.LEFT);

    // The machine, relative to the dock block: the right rack wall is x = 1, rack position n at z = -n, level l at
    // y = l. The station stands at level 2 over a pillar; its back face is east (x = 2).
    private static final BlockPos STATION_REL = new BlockPos(1, 2, -5);
    private static final BlockPos PILLAR_LOW = new BlockPos(1, 0, -5);
    private static final BlockPos DIRT_FUNNEL = new BlockPos(1, 2, -4);
    private static final BlockPos BASIN = new BlockPos(1, 1, -4);
    private static final BlockPos INPUT_REL = new BlockPos(1, 0, -3);
    /** On the station's back face, pushing east: it drains the station's tank (design §5.3). */
    private static final BlockPos PUMP = new BlockPos(2, 2, -5);
    private static final BlockPos PUMP_COG = new BlockPos(2, 2, -6);
    private static final BlockPos PUMP_MOTOR = new BlockPos(3, 2, -6);
    /**
     * Out of the pump, down and round into the Basin's east side: every pipe with exactly the two connections of this
     * path ({@link #placePipes}), so no pipe has an open end that pours the water away.
     */
    private static final List<BlockPos> PIPES = List.of(new BlockPos(3, 2, -5), new BlockPos(3, 1, -5),
            new BlockPos(3, 1, -4), new BlockPos(2, 1, -4));
    private static final BlockPos MIXER = new BlockPos(1, 3, -4);
    private static final BlockPos MIXER_COG = new BlockPos(2, 3, -4);
    private static final BlockPos MIXER_MOTOR = new BlockPos(2, 2, -4);

    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final ItemKey BUCKET = ItemKey.of(Items.BUCKET);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final String WATER_ID = "minecraft:water";
    private static final int RUN_MB = 250;
    private static final int BAY_MB = 8000;
    private static final int EMPTY_BUCKETS = 16;
    private static final int DIRT_STOCK = 64;
    private static final int ORDER = 8;
    /** One trip: the order's whole line, which is exactly one station compartment (min of the four bounds). */
    private static final int TRIP_MB = ORDER * RUN_MB;

    private static final int HOTBAR_DIRT = 0;
    private static final int HOTBAR_MUD = 1;
    private static final int HOTBAR_WATER = 2;
    private static final int HOTBAR_TANK = 3;
    private static final int HOTBAR_WRENCH = 4;
    private static final int PATTERN_SLOT = 0;
    private static final int MAX_SCROLL_NOTCHES = 40;

    private static final int CLEAR_MARGIN = 6;
    private static final int CLEAR_HEIGHT = 8;
    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int MOMENT_TIMEOUT_TICKS = 3000;
    private static final int ORDER_TIMEOUT_TICKS = 9000;
    private static final int LANGUAGE_TIMEOUT_TICKS = 1200;
    private static final int SETTLE_TICKS = 6;
    private static final int CLICK_GAP_TICKS = 3;
    /** Ticks into the travel to the station the carrying moment is frozen at. */
    private static final int CARRY_TICKS = 3;
    private static final long RUN_TIMEOUT_MILLIS = 12L * 60L * 1000L;

    /** The dock's top face, on its east strip, clear of the mast-height value box in the middle (as in cranelights). */
    private static final double DOCK_TOP = WarehouseRailBlock.HEIGHT_PIXELS / 16.0;
    private static final Vec3 DOCK_STRIP = new Vec3(0.88, DOCK_TOP, 0.5);
    private static final Vec3 DOCK_CLICK_EYE = new Vec3(2.6, 2.8, 0.0);

    private static final CameraView OVERVIEW = CameraView.of("overview", 9.5, 5.5, 0.5, 2.0, 1.5, -4.0);
    private static final CameraView MACHINE_VIEW = CameraView.of("machine", 7.0, 4.0, -1.5, 2.2, 1.5, -4.5);
    private static final CameraView AT_STATION = CameraView.of("station", -0.8, 3.6, -4.5, 1.2, 2.5, -4.5);
    private static final CameraView AT_TERMINAL = CameraView.of("terminal", 0.5, 2.3, -1.6, -0.5, 0.6, -2.5);
    /** From the aisle's north end, looking at the crane's front (its tank window) and its arm in the bay. */
    private static final CameraView AT_BAY = CameraView.of("bay", 0.5, 2.1, -3.2, 0.7, 0.4, -0.5);
    /** From beyond the aisle's north end: the tank at the crane's base and its head at the station above. */
    private static final CameraView POURING_VIEW = CameraView.of("pouring", -0.2, 1.7, -8.2, 0.7, 1.3, -4.5);
    private static final CameraView DOCK_GOGGLES = CameraView.of("goggles-dock", 3.4, 3.0, 0.5, DOCK_STRIP.x,
            DOCK_TOP, DOCK_STRIP.z);
    /** From above the pump's cog, at the station's top face (the pump covers its back face). */
    private static final CameraView STATION_GOGGLES = CameraView.of("goggles-station", 2.6, 4.6, -6.6, 1.5, 3.0,
            -5.5);
    /**
     * A crane's tank close-up: this far ahead of the crane in the middle of the aisle, the eye high enough that the
     * (creative, not spectator) player stands above the rails and clear of the rack walls.
     */
    private static final double TANK_VIEW_AHEAD = 2.2;
    private static final double TANK_VIEW_ABOVE = 2.0;
    private static final double TANK_LOOK_AHEAD = 0.45;
    private static final double TANK_LOOK_HEIGHT = 0.33;

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, PUMPING, CARRYING, POURING, STATION
    }

    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    private final TankFrameWatch frames = new TankFrameWatch();
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    private volatile Map<ItemKey, Long> baseline = Map.of();
    private volatile Map<FluidKey, Long> fluidBaseline = Map.of();
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    private volatile int crafted;
    private volatile int mostInCraneTank;
    private volatile int mostInStationTank;
    private volatile boolean sawPour;
    private volatile boolean sawSupply;
    private volatile boolean sawWaterInBasin;
    private volatile Moment armed = Moment.NONE;
    private volatile Moment reached = Moment.NONE;
    /** The level the world was saved from; the first tick of another level checks the crane after the rejoin. */
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;
    @Nullable
    private CranePhase trackedPhase;
    private long phaseSince;
    private boolean filtersSet;
    private volatile String englishDockLine = "";
    private volatile List<String> englishStationRows = List.of();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, WORLD_FOLDER, GameType.CREATIVE);
    }

    @Override
    public void setup(VisualScript script) {
        script.client(TAG + "give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "cranetank run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the aisle, the station and the machine", this::buildScene)
                .serverUntil(TAG + "wait until the controller has every member and the stock", this::sceneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "the player flies, wears goggles and holds the pattern items, the tank and a wrench",
                        CraneTankVisualScenario::equipPlayer);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(OVERVIEW, "scene");
        script.shotFrom(MACHINE_VIEW, "scene");
        if (pass != VisualPass.FLYWHEEL)
            return;
        fitChapter(script);
        patternChapter(script);
        orderChapter(script);
        takeOutChapter(script);
        script.client(TAG + "every check passed",
                context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English and German (tank fitted with a "
                        + "real click, pattern with a fluid cell written with real clicks, order of {} mud from the "
                        + "terminal, the crane pumped {} mB at the bay and poured them into the station, pump and "
                        + "pipes into the Basin, exact item and fluid ledger on every tick with no FILL job and no "
                        + "bucket moved, the drawn fill level checked on every frame ({}), a save and rejoin while "
                        + "the tank carries, dock and station goggles, the wrench refused during the pour trip and "
                        + "the empty tank taken out)", ORDER, TRIP_MB, frames.summary()));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder("crafted=" + crafted + " moment=" + reached);
        ClientLevel level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane) {
            status.append(" phase=").append(crane.craneState().phase()).append(" x=")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", crane.craneState().pose().x()))
                    .append(" tank=").append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString)
                            .orElse("empty") + "/" + crane.tank().millibuckets() : "none");
            DrawnTank drawn = crane.lastDrawnTank();
            if (drawn != null)
                status.append(" drawn=").append(drawn.drawn() ? drawn.shownMb() : "none");
        }
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- chapter 1: the tank goes in with a real click ---------------------------------------------------------------

    private void fitChapter(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_TANK, "the Crane Fluid Tank",
                stack -> stack.is(WareworksItems.CRANE_FLUID_TANK.get()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, dockClick("the dock with the Crane Fluid Tank"));
        script.serverUntil(TAG + "wait until the dock has the tank",
                        (server, context) -> dock(server.overworld(), context.origin()).hasTank(), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the click fitted an empty tank and the dock kept its aisle", (server, context) -> {
                    StackerCraneBlockEntity crane = dock(server.overworld(), context.origin());
                    if (!crane.tank().isEmpty() || crane.facing() != AISLE || !crane.isControllerLinked())
                        throw new VisualTestException("after the click the dock holds " + crane.tank().millibuckets()
                                + " mB, faces " + crane.facing() + ", linked " + crane.isControllerLinked());
                    // A creative player keeps the item: it leaves the hotbar, so the take-out finds exactly one.
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_TANK, ItemStack.EMPTY);
                    player.inventoryMenu.broadcastChanges();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click with the Crane Fluid Tank fitted it, empty, "
                            + "to the dock, which kept its aisle");
                })
                .until(TAG + "the client sees the tank", context -> clientDock(context).hasTank(), SYNC_TIMEOUT_TICKS)
                .client(TAG + "start the per-frame check of the drawn fill level", frames::start);
        GoggleShots.reach(script, NAME, 0.0);
        script.camera("tank-fitted", CraneTankVisualScenario::tankView)
                .until(TAG + "a frame drew the empty tank", context -> frames.lastMatches(mb -> mb == 0),
                        SYNC_TIMEOUT_TICKS)
                .shot("cranetank-fitted");
    }

    /** The Crane Fluid Tank's key, looked up late: the scenario class loads before the item registry is bound. */
    private static ItemKey tankItem() {
        return ItemKey.of(WareworksItems.CRANE_FLUID_TANK.get());
    }

    private static ArmVisualScenario.Click dockClick(String label) {
        return new ArmVisualScenario.Click(label, BlockPos.ZERO, Direction.UP, DOCK_STRIP, DOCK_CLICK_EYE);
    }

    // --- chapter 2: the pattern, written in the station's screen ----------------------------------------------------

    private void patternChapter(VisualScript script) {
        script.camera(AT_STATION)
                .server(TAG + "open the station's screen", CraneTankVisualScenario::openStationScreen)
                .until(TAG + "wait for the station screen",
                        context -> context.minecraft().screen instanceof WarehouseProductionScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
        FeederVisualScenario.patternEntry(script, PATTERN_SLOT, HOTBAR_DIRT, Items.DIRT, 0);
        fluidEntry(script);
        scrollFluid(script, RUN_MB);
        FeederVisualScenario.patternEntry(script, PATTERN_SLOT, HOTBAR_MUD, Items.MUD, ProductionMenuLayout.RESULT_CELL);
        script.client(TAG + "check the fluid cell", context -> {
                    FluidCell cell = productionScreen(context).state().fluid(PATTERN_SLOT, 0).orElseThrow(
                            () -> new VisualTestException("the pattern has no fluid cell"));
                    if (!cell.fluid().equals(WATER_ID) || cell.millibuckets() != RUN_MB)
                        throw new VisualTestException("the fluid cell reads " + cell);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the fluid cell reads {}", cell);
                })
                .shot("cranetank-pattern")
                .client(TAG + "close the station screen", CraneTankVisualScenario::closeScreen)
                .until(TAG + "wait until the station screen is closed",
                        context -> context.minecraft().screen == null, SCREEN_TIMEOUT_TICKS)
                .server(TAG + "check what the warehouse makes of the pattern", this::assertPattern)
                .server(TAG + "put the pattern items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
    }

    /** Picks the water bucket up, clicks it into fluid cell 0 and puts it back: the cell is a ghost, nothing is taken. */
    private static void fluidEntry(VisualScript script) {
        script.client(TAG + "pick up the water bucket",
                        context -> ScreenInput.click(context.minecraft(),
                                ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_WATER)))
                .until(TAG + "the water bucket hangs on the mouse",
                        context -> productionScreen(context).getMenu().getCarried().is(Items.WATER_BUCKET),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click fluid cell 0 with the bucket",
                        context -> ScreenInput.click(context.minecraft(),
                                ScreenInput.productionFluidCell(productionScreen(context), 0)))
                .until(TAG + "the server wrote water into fluid cell 0",
                        context -> productionScreen(context).state().fluid(PATTERN_SLOT, 0)
                                .filter(cell -> cell.fluid().equals(WATER_ID)).isPresent(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put the bucket back",
                        context -> ScreenInput.click(context.minecraft(),
                                ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_WATER)))
                .until(TAG + "the bucket is back in its slot",
                        context -> productionScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    /** Mouse-wheel notches over fluid cell 0 until it reads {@code target} mB, one notch per answer of the server. */
    private static void scrollFluid(VisualScript script, int target) {
        int[] scrolledAt = {-1};
        script.until(TAG + "scroll the fluid cell to " + target + " mB", context -> {
            WarehouseProductionScreen screen = productionScreen(context);
            int shown = screen.state().fluid(PATTERN_SLOT, 0).map(FluidCell::millibuckets).orElse(0);
            if (shown == target)
                return true;
            if (shown != scrolledAt[0]) {
                scrolledAt[0] = shown;
                ScreenInput.scroll(context.minecraft(), ScreenInput.productionFluidCell(screen, 0),
                        shown < target ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_NOTCHES * 20);
    }

    private void assertPattern(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        WarehouseProductionBlockEntity station = station(level, context.origin());
        if (station.activePatterns().size() != 1
                || !station.activePatterns().getFirst().fluids().equals(List.of(new FluidCell(WATER_ID, RUN_MB))))
            throw new VisualTestException("the station plans with " + station.activePatterns());
        if (!controller(level, context.origin()).producibleKeys().contains(MUD))
            throw new VisualTestException("the aisle does not offer the mud");
        LOGGER.info(PREFIX + TAG + "CHECK PASS the station's pattern is dirt + {} mB water -> mud and the terminal "
                + "offers the mud", RUN_MB);
    }

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        for (int slot : new int[] {HOTBAR_DIRT, HOTBAR_MUD, HOTBAR_WATER})
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
        ServerLevel level = server.overworld();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        baseline = SceneItemCensus.take(level, censusBox);
        fluidBaseline = SceneFluidCensus.take(level, censusBox);
        if (baseline.getOrDefault(tankItem(), 0L) != 1L || fluidBaseline.getOrDefault(WATER, 0L) != BAY_MB)
            throw new VisualTestException("the baseline lacks the fitted tank or the bay's water: "
                    + SceneItemCensus.describe(baseline) + " / " + SceneFluidCensus.describe(fluidBaseline));
        LOGGER.info(PREFIX + TAG + "baseline census {} and {}", SceneItemCensus.describe(baseline),
                SceneFluidCensus.describe(fluidBaseline));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    // --- the per-tick watch: ledger, rules and frozen moments --------------------------------------------------------

    /**
     * Every server tick: no {@code FILL} job and no bucket in the crane's head; the item census plus the Basin's hidden
     * {@code Overflow} buffer and the fluid census (bay, crane tank, station tank, Basin) are the baseline plus a whole
     * number of crafts, each a dirt turned into a mud and 250 mB of water gone; then the armed moment, if reached,
     * freezes the ticks.
     */
    private void tick(MinecraftServer server) {
        if (!ledgerOn)
            return;
        ServerLevel level = server.overworld();
        BlockPos dock = origin;
        if (dock == null || !SceneItemCensus.isFullyLoaded(level, censusBox))
            return;
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is gone");
        ServerLevel saved = levelAtSave;
        if (saved != null && saved != level) {
            levelAtSave = null;
            if (!crane.hasTank() || crane.tank().millibuckets() != TRIP_MB
                    || !crane.tank().fluid().equals(Optional.of(WATER))
                    || crane.currentJob().filter(job -> job.type() == JobType.POUR).isEmpty())
                throw new VisualTestException("on the first tick after the rejoin the crane holds "
                        + crane.tank().millibuckets() + " mB of " + crane.tank().fluid() + ", job "
                        + crane.currentJob());
            rejoinChecked = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS on the first tick after the rejoin (game time {}) the crane carries "
                    + "{} mB of water on its pour job, phase {}", level.getGameTime(), TRIP_MB,
                    crane.craneState().phase());
        }
        crane.currentJob().ifPresent(job -> {
            if (job.type() == JobType.FILL)
                throw new VisualTestException("the crane has a FILL job: " + job);
            if (job.type() == JobType.POUR)
                sawPour = true;
            if (job.type() == JobType.SUPPLY)
                sawSupply = true;
        });
        for (HeldItems.Entry entry : crane.heldItems().entries())
            if (entry.key().equals(BUCKET) || entry.key().equals(WATER_BUCKET))
                throw new VisualTestException("the crane's head holds " + entry);
        mostInCraneTank = Math.max(mostInCraneTank, crane.tank().millibuckets());
        WarehouseProductionBlockEntity station = station(level, dock);
        long inStation = station.tank().amountOf(WATER);
        mostInStationTank = (int) Math.max(mostInStationTank, inStation);
        long inBasin = water(level, dock.offset(BASIN));
        if (inBasin > 0)
            sawWaterInBasin = true;

        Map<ItemKey, Long> items = SceneItemCensus.plusAll(SceneItemCensus.take(level, censusBox),
                basinOverflow(level, dock));
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        boolean matched = false;
        for (int made = 0; made <= ORDER && !matched; made++) {
            Map<ItemKey, Long> expected = SceneItemCensus.plus(baseline, DIRT, -made);
            expected = SceneItemCensus.plus(expected, MUD, made);
            if (expected.equals(items)
                    && SceneFluidCensus.plus(fluidBaseline, WATER, -(long) RUN_MB * made).equals(fluid)) {
                if (made != crafted)
                    LOGGER.info(PREFIX + TAG + "ledger {} mud made (crane tank {} mB, station {} mB, Basin {} mB, "
                            + "bay {} mB)", made, crane.tank().millibuckets(), inStation, inBasin,
                            bay(level, dock).millibuckets());
                crafted = made;
                matched = true;
            }
        }
        if (!matched)
            throw new VisualTestException("conservation violated: items " + SceneItemCensus.describe(items)
                    + " and fluid " + SceneFluidCensus.describe(fluid) + " are no whole number of crafts away from "
                    + SceneItemCensus.describe(baseline) + " / " + SceneFluidCensus.describe(fluidBaseline)
                    + " (crane tank " + crane.tank().millibuckets() + " mB, station " + inStation + " mB, Basin "
                    + inBasin + " mB)");

        CranePhase phase = crane.craneState().phase();
        long now = level.getGameTime();
        if (phase != trackedPhase) {
            trackedPhase = phase;
            phaseSince = now;
        }
        Moment moment = armed;
        if (moment != Moment.NONE && reachedMoment(moment, crane, phase, now - phaseSince, inStation, inBasin)) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): phase {} for {} ticks, crane tank {} mB, station "
                    + "{} mB, Basin {} mB", moment, now, phase, now - phaseSince, crane.tank().millibuckets(),
                    inStation, inBasin);
        }
    }

    private static boolean reachedMoment(Moment moment, StackerCraneBlockEntity crane, CranePhase phase,
            long inPhase, long inStation, long inBasin) {
        boolean pour = crane.currentJob().filter(job -> job.type() == JobType.POUR).isPresent();
        int half = Math.max(1, WareworksConfig.transferTicks() / 2);
        return switch (moment) {
            case PUMPING -> pour && phase == CranePhase.PICK && inPhase >= half;
            case CARRYING -> pour && phase == CranePhase.TRAVEL_TO_TARGET && inPhase >= CARRY_TICKS
                    && crane.tank().millibuckets() == TRIP_MB;
            case POURING -> pour && phase == CranePhase.DROP && inPhase >= half;
            case STATION -> inStation > 0 && inBasin > 0;
            case NONE -> false;
        };
    }

    /** What the Basin has made and not yet poured out: a buffer no item capability shows (as in fluidpattern). */
    private static List<ItemStack> basinOverflow(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(BASIN)) instanceof BasinBlockEntity basin))
            return List.of();
        List<ItemStack> stacks = new java.util.ArrayList<>();
        for (net.minecraft.nbt.Tag tag : basin.saveWithoutMetadata(level.registryAccess()).getList("Overflow",
                net.minecraft.nbt.Tag.TAG_COMPOUND))
            stacks.add(ItemStack.parseOptional(level.registryAccess(), (net.minecraft.nbt.CompoundTag) tag));
        return stacks;
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
        frames.check();
    }

    /** Arms {@code moment}, unfreezes, and waits until the per-tick watch has frozen the ticks there. */
    private void freezeAt(VisualScript script, Moment moment, String what) {
        script.server(TAG + "arm the moment " + moment, (server, context) -> {
                    reached = Moment.NONE;
                    armed = moment;
                })
                .freeze(false)
                .serverUntil(TAG + "wait until " + what + " and the ticks are frozen", (server, context) -> {
                    check();
                    return reached == moment;
                }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen moment " + moment,
                        context -> context.minecraft().level != null
                                && context.minecraft().level.tickRateManager().isFrozen(), SYNC_TIMEOUT_TICKS);
    }

    // --- chapter 3: the order, the frozen moments, a save and rejoin while carrying ---------------------------------

    private void orderChapter(VisualScript script) {
        script.camera(AT_TERMINAL)
                .server(TAG + "open the terminal screen", CraneTankVisualScenario::openTerminalScreen)
                .until(TAG + "wait until the terminal offers the mud",
                        context -> context.minecraft().screen instanceof WarehouseTerminalScreen terminal
                                && terminal.hasStock() && terminal.entry(MUD).isPresent(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "scroll the requested amount to " + ORDER,
                        context -> TerminalOrder.scrollAmount(context, NAME, ORDER))
                .waitTicks(SETTLE_TICKS)
                // Armed before the click: the crane may pump as soon as the order is in.
                .server(TAG + "arm the moment PUMPING", (server, context) -> {
                    reached = Moment.NONE;
                    armed = Moment.PUMPING;
                })
                .client(TAG + "click the mud cell", context -> TerminalOrder.clickCell(context, NAME, MUD))
                .serverUntil(TAG + "wait until the order is in", this::orderIn, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "close the terminal screen", CraneTankVisualScenario::closeScreen)
                .until(TAG + "wait until the terminal screen is closed",
                        context -> context.minecraft().screen == null, SCREEN_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the crane pumps at the bay and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.PUMPING;
                        }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen pump", context -> context.minecraft().level != null
                        && context.minecraft().level.tickRateManager().isFrozen(), SYNC_TIMEOUT_TICKS);
        drawnMoment(script, "pumping", mb -> mb > 0 && mb < TRIP_MB, CranePhase.PICK);
        script.shot("cranetank-pumping")
                .camera(AT_BAY)
                .shot("cranetank-pumping-bay");

        freezeAt(script, Moment.CARRYING, "the crane carries the water to the station");
        drawnMoment(script, "carrying", mb -> mb == TRIP_MB, CranePhase.TRAVEL_TO_TARGET);
        script.shot("cranetank-carrying")
                .shotFrom(OVERVIEW, "cranetank-carrying");
        dockGoggles(script, "dock-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        dockGoggles(script, "dock-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        wrenchRefused(script);
        script.server(TAG + "save the world while the tank carries", (server, context) -> {
            check();
            StackerCraneBlockEntity crane = dock(server.overworld(), context.origin());
            if (crane.tank().millibuckets() != TRIP_MB || crane.currentJob().filter(job -> job.type() == JobType.POUR)
                    .isEmpty())
                throw new VisualTestException("the crane does not carry its pour at the save: " + crane.tank()
                        .millibuckets() + " mB, job " + crane.currentJob());
            LOGGER.info(PREFIX + TAG + "saving with {} mB of water in the crane's tank, phase {}", TRIP_MB,
                    crane.craneState().phase());
            // The watch keeps running: it checks the crane on the first tick of the new server (the crane pours
            // within the rejoin's settling ticks) and freezes the pour; until the box is loaded it counts nothing.
            trackedPhase = null;
            reached = Moment.NONE;
            armed = Moment.POURING;
            rejoinChecked = false;
            levelAtSave = server.overworld();
            server.saveEverything(true, true, true);
        });
        VisualWorld.reload(script, worldProfile());
        RealClicks.fly(script, NAME);
        script.serverUntil(TAG + "the scene is loaded and the warehouse ready after the rejoin",
                        (server, context) -> SceneItemCensus.isFullyLoaded(server.overworld(), censusBox)
                                && controller(server.overworld(), context.origin()).status() == ControllerStatus.READY,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "CHECK the tank still carried the pour after the rejoin", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the crane after the rejoin");
                    if (controller(server.overworld(), context.origin()).productionOrders().stream()
                            .noneMatch(order -> order.result().equals(MUD) && order.isOpen()))
                        throw new VisualTestException("the mud order is gone after the rejoin");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the mud order is open after the rejoin");
                })
                .serverUntil(TAG + "wait until the crane pours into the station and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.POURING;
                        }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen pour", context -> context.minecraft().level != null
                        && context.minecraft().level.tickRateManager().isFrozen(), SYNC_TIMEOUT_TICKS);
        drawnMoment(script, "pouring", mb -> mb > 0 && mb < TRIP_MB, CranePhase.DROP);
        script.shot("cranetank-pouring-tank")
                .camera(POURING_VIEW)
                .shot("cranetank-pouring");

        freezeAt(script, Moment.STATION, "the pump has water in the Basin");
        script.camera(MACHINE_VIEW).shot("cranetank-station");
        // The goggle summary is synced under a game-time throttle, and the frozen game time holds it back: since the
        // rejoin the client still has the empty summary of a freshly loaded station. Observe it once and send it.
        script.server(TAG + "sync the station's goggle summary the frozen ticks hold back", (server, context) -> {
                    WarehouseProductionBlockEntity station = station(server.overworld(), context.origin());
                    station.onGoggleObserved();
                    station.sendData();
                })
                .until(TAG + "the client knows the station's pattern and order",
                        context -> clientStation(context).productionSummary().patterns() > 0, SYNC_TIMEOUT_TICKS);
        stationGoggles(script, "station-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        stationGoggles(script, "station-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        script.freeze(false)
                .serverUntil(TAG + "wait until the order is made and in the terminal", this::orderDone,
                        ORDER_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the crane is back at rest", (server, context) -> {
                    check();
                    StackerCraneBlockEntity crane = dock(server.overworld(), context.origin());
                    return crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE;
                }, ORDER_TIMEOUT_TICKS)
                .server(TAG + "check the end of the order", this::assertDone);
        script.shotFrom(MACHINE_VIEW, "cranetank-done");
    }

    private ServerTickWatch requireWatch() {
        ServerTickWatch running = watch;
        if (running == null)
            throw new VisualTestException("the per-tick watch is not running");
        return running;
    }

    /**
     * At a frozen moment: the client crane is in {@code phase} and the last frame the renderer drew showed a level
     * {@code expected} accepts (the frame watch has already compared it with the synced state).
     */
    private void drawnMoment(VisualScript script, String what, IntPredicate expected, CranePhase phase) {
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(what + "-tank", CraneTankVisualScenario::tankView);
        ArmVisualScenario.untilOrFail(script, TAG + "a frame drew the tank " + what,
                context -> clientDock(context).craneState().phase() == phase && frames.lastMatches(expected),
                SYNC_TIMEOUT_TICKS, context -> "the client crane is in " + clientDock(context).craneState().phase()
                        + ", the last frame drew " + frames.last());
        script.client(TAG + "CHECK the drawn level " + what, context -> {
            frames.check();
            LOGGER.info(PREFIX + TAG + "CHECK PASS the tank drawn {}: {} (synced {} mB)", what, frames.last(),
                    clientDock(context).tank().millibuckets());
        });
    }

    /** Low in front of the client crane, looking at its tank window on the chassis front. */
    private static CameraView tankView(VisualContext context) {
        double x = clientDock(context).craneState().pose().x();
        Vec3 floor = new Vec3(0.5, 0.0, 0.5).add(Vec3.atLowerCornerOf(AISLE.getNormal()).scale(x));
        Vec3 ahead = Vec3.atLowerCornerOf(AISLE.getNormal());
        Vec3 eye = floor.add(ahead.scale(TANK_VIEW_AHEAD)).add(0.0, TANK_VIEW_ABOVE, 0.0);
        Vec3 target = floor.add(ahead.scale(TANK_LOOK_AHEAD)).add(0.0, TANK_LOOK_HEIGHT, 0.0);
        return new CameraView("tank", eye, target);
    }

    private void dockGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, DOCK_GOGGLES, label, pos -> pos,
                context -> clientDock(context).tank().millibuckets() == TRIP_MB, context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin());
                    String line = CraneGoggleInfo.tankLine(clientDock(context).tank()).component().getString();
                    if (code.equals("en_us"))
                        englishDockLine = line;
                    else
                        requireTranslated(line, englishDockLine);
                    String fluidName = WATER.hoverName().getString();
                    if (!line.contains(fluidName))
                        throw new VisualTestException("the tank line '" + line + "' does not name " + fluidName);
                    GoggleShots.requireLine(lines, line);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the dock's goggles in {} say '{}': {}", code, line, lines);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    private void stationGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, STATION_GOGGLES, label, pos -> pos.offset(STATION_REL),
                context -> clientStation(context).tank().amountOf(WATER) > 0, context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(STATION_REL));
                    List<String> rows = clientStation(context).tankGoggleRows().stream()
                            .map(row -> row.component().getString()).toList();
                    if (rows.isEmpty())
                        throw new VisualTestException("the station shows no tank rows");
                    if (code.equals("en_us"))
                        englishStationRows = rows;
                    else
                        requireTranslated(rows.getFirst(), englishStationRows.getFirst());
                    String fluidName = WATER.hoverName().getString();
                    if (!rows.getFirst().contains(fluidName))
                        throw new VisualTestException("the first tank row '" + rows.getFirst() + "' does not name "
                                + fluidName);
                    for (String row : rows)
                        GoggleShots.requireLine(lines, row);
                    for (String stale : List.of(
                            WareworksLang.translateDirect(WareworksLang.GOGGLES_PRODUCTION_NO_PATTERNS).getString(),
                            WareworksLang.translateDirect(WareworksLang.GOGGLES_NO_AISLE).getString()))
                        if (lines.stream().anyMatch(line -> line.contains(stale)))
                            throw new VisualTestException("the station's goggles say '" + stale + "': " + lines);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the station's goggles in {} show its tank: {}", code, rows);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    private static void requireTranslated(String translated, String english) {
        if (translated.isBlank() || translated.equals(english))
            throw new VisualTestException("'" + translated + "' is no translation of '" + english + "'");
    }

    /** A real wrench click on the dock while its crane carries the pour: refused, the tank and its water stay. */
    private void wrenchRefused(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WRENCH, "the wrench",
                stack -> stack.is(AllItems.WRENCH.get()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, dockClick("the dock with the wrench during the pour trip"));
        RequesterVisualScenario.actionBar(script, "the busy tank",
                context -> WareworksLang.translateDirect(WareworksLang.CRANE_TANK_BUSY));
        script.server(TAG + "CHECK the wrench took nothing out and turned nothing", (server, context) -> {
                    check();
                    StackerCraneBlockEntity crane = dock(server.overworld(), context.origin());
                    ServerPlayer player = context.serverPlayer(server);
                    if (!crane.hasTank() || crane.tank().millibuckets() != TRIP_MB || crane.facing() != AISLE
                            || player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()) != 0)
                        throw new VisualTestException("after the refused wrench click the dock has tank "
                                + crane.hasTank() + " with " + crane.tank().millibuckets() + " mB, faces "
                                + crane.facing() + "; the player holds " + player.getInventory().countItem(
                                        WareworksItems.CRANE_FLUID_TANK.get()) + " tank(s)");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the wrench was refused during the pour trip: the tank keeps "
                            + "its {} mB and the aisle did not turn", TRIP_MB);
                })
                .client(TAG + "show the GUI for the action bar", context -> context.minecraft().options.hideGui = false)
                .shot("cranetank-wrench-busy")
                .client(TAG + "hide the GUI again", context -> context.minecraft().options.hideGui = true);
        GoggleShots.reach(script, NAME, 0.0);
    }

    private boolean orderIn(MinecraftServer server, VisualContext context) {
        check();
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller(server.overworld(), context.origin())
                .productionOrders();
        if (orders.isEmpty())
            return false;
        ProductionOrder<ItemKey, RackPosition> order = orders.getLast();
        if (!order.result().equals(MUD) || order.resultAmount() != ORDER)
            throw new VisualTestException("the click created " + orders);
        List<SupplyLine<ItemKey>> fluidLines = order.lines().stream().filter(SupplyLine::isFluid).toList();
        if (fluidLines.size() != 1 || !fluidLines.getFirst().isTank())
            throw new VisualTestException("the order's fluid lines are not one tank line: " + fluidLines);
        LOGGER.info(PREFIX + TAG + "CHECK PASS one production order of {} mud from the terminal click, its water line "
                + "goes by tank: {}", ORDER, order);
        return true;
    }

    private boolean orderDone(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller(level, dock).productionOrders();
        return !orders.isEmpty() && orders.stream().allMatch(order -> order.state() == ProductionOrderState.COMPLETE)
                && terminal(level, dock).bufferedItems().count(MUD) == baseline.getOrDefault(MUD, 0L) + ORDER
                && crafted == ORDER;
    }

    private void assertDone(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        StackerCraneBlockEntity crane = dock(level, dock);
        WarehouseProductionBlockEntity station = station(level, dock);
        if (!sawPour || !sawSupply || !sawWaterInBasin || mostInCraneTank != TRIP_MB || mostInStationTank != TRIP_MB)
            throw new VisualTestException("the run did not see the whole route: pour job " + sawPour + ", supply job "
                    + sawSupply + ", water in the Basin " + sawWaterInBasin + ", crane tank at most " + mostInCraneTank
                    + " mB, station tank at most " + mostInStationTank + " mB");
        if (!crane.tank().isEmpty() || crane.tank().fluid().isPresent() || !station.tank().isEmpty()
                || water(level, dock.offset(BASIN)) != 0)
            throw new VisualTestException("water is left: crane " + crane.tank().millibuckets() + " mB of "
                    + crane.tank().fluid() + ", station empty " + station.tank().isEmpty() + ", Basin "
                    + water(level, dock.offset(BASIN)) + " mB");
        long buckets = controller(level, dock).countOf(BUCKET);
        if (buckets != EMPTY_BUCKETS || controller(level, dock).countOf(WATER_BUCKET) != 0)
            throw new VisualTestException("the warehouse's buckets moved: " + buckets + " empty in stock");
        LOGGER.info(PREFIX + TAG + "CHECK PASS {} mud made through one pour trip of {} mB (crane tank and station tank "
                + "at most {} mB each), the crane's tank empty and its fluid forgotten, station and Basin empty, the "
                + "{} empty buckets untouched; {} server ticks watched", ORDER, TRIP_MB, TRIP_MB, EMPTY_BUCKETS,
                requireWatch().ticks());
    }

    // --- chapter 4: the empty tank comes out --------------------------------------------------------------------------

    private void takeOutChapter(VisualScript script) {
        script.server(TAG + "stop the per-tick ledger", (server, context) -> {
            ServerTickWatch running = requireWatch();
            running.check();
            running.stop();
            ledgerOn = false;
            watch = null;
        });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WRENCH, "the wrench",
                stack -> stack.is(AllItems.WRENCH.get()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, dockClick("the dock with the wrench after the order"));
        script.serverUntil(TAG + "wait until the dock has no tank",
                        (server, context) -> !dock(server.overworld(), context.origin()).hasTank(), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the empty tank came out into the inventory and the census", (server, context) -> {
                    ServerLevel level = server.overworld();
                    StackerCraneBlockEntity crane = dock(level, context.origin());
                    ServerPlayer player = context.serverPlayer(server);
                    int tanks = 0;
                    boolean keepsFluid = false;
                    for (ItemStack stack : player.getInventory().items)
                        if (stack.is(WareworksItems.CRANE_FLUID_TANK.get())) {
                            tanks += stack.getCount();
                            keepsFluid |= CraneFluidTankItem.content(stack).isPresent();
                        }
                    if (tanks != 1 || keepsFluid || crane.facing() != AISLE || !crane.isControllerLinked())
                        throw new VisualTestException("the take-out gave " + tanks + " tank(s), keeping fluid "
                                + keepsFluid + "; the dock faces " + crane.facing() + ", linked "
                                + crane.isControllerLinked());
                    Map<ItemKey, Long> expected = SceneItemCensus.plus(SceneItemCensus.plus(SceneItemCensus.plus(
                            baseline, DIRT, -ORDER), MUD, ORDER), tankItem(), -1);
                    Map<ItemKey, Long> items = SceneItemCensus.plusAll(SceneItemCensus.take(level, censusBox),
                            basinOverflow(level, context.origin()));
                    Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
                    Map<FluidKey, Long> expectedFluid = SceneFluidCensus.plus(fluidBaseline, WATER,
                            -(long) RUN_MB * ORDER);
                    if (!expected.equals(items) || !expectedFluid.equals(fluid))
                        throw new VisualTestException("after the take-out the census is " + SceneItemCensus.describe(
                                items) + " / " + SceneFluidCensus.describe(fluid) + ", expected "
                                + SceneItemCensus.describe(expected) + " / " + SceneFluidCensus.describe(
                                        expectedFluid));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real wrench click took the empty tank out into the "
                            + "inventory (no content), the dock kept its aisle, the census is exact: {} / {}",
                            SceneItemCensus.describe(items), SceneFluidCensus.describe(fluid));
                })
                .until(TAG + "the client has no tank on the crane", context -> !clientDock(context).hasTank(),
                        SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
        script.camera("takeout-tank", CraneTankVisualScenario::tankView);
        ArmVisualScenario.untilOrFail(script, TAG + "a frame drew the crane without a tank",
                context -> frames.lastDrawnNothing(), SYNC_TIMEOUT_TICKS,
                context -> "the last frame drew " + frames.last());
        script.shot("cranetank-takeout")
                .client(TAG + "stop the per-frame check", context -> {
                    frames.check();
                    frames.stop();
                    if (frames.checkedDraws() < 1 || frames.pumpingDraws() < 1 || frames.pouringDraws() < 1)
                        throw new VisualTestException("the frame check saw too little: " + frames.summary());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS every drawn fill level matched the synced state: {}",
                            frames.summary());
                });
    }

    // --- build (server thread) ---------------------------------------------------------------------------------------

    private void placeMotors(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos column = new BlockPos(0, level.getMinBuildHeight(), 0);
        if (!level.isLoaded(column))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos dock = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(dock);
        origin = dock;
        censusBox = AABB.encapsulatingFullBlocks(dock.offset(-CLEAR_MARGIN, -3, CLEAR_MARGIN),
                dock.offset(CLEAR_MARGIN, CLEAR_HEIGHT, -RAILS - CLEAR_MARGIN));
        for (BlockPos pos : BlockPos.betweenClosed(dock.offset(-CLEAR_MARGIN, 0, CLEAR_MARGIN),
                dock.offset(CLEAR_MARGIN, CLEAR_HEIGHT, -RAILS - CLEAR_MARGIN)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(dock.below(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(CreativeMotorBlock.FACING, Direction.UP));
        motorAt(level, dock.offset(PUMP_MOTOR), Direction.WEST);
        motorAt(level, dock.offset(MIXER_MOTOR), Direction.UP);
    }

    private static void motorAt(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING,
                facing));
    }

    private void buildScene(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        motor(level, dock.below()).generatedSpeed.setValue(CRANE_RPM);
        motor(level, dock.offset(PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);
        motor(level, dock.offset(MIXER_MOTOR)).generatedSpeed.setValue(MIXER_RPM);
        level.setBlockAndUpdate(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int n = 1; n <= RAILS; n++)
            level.setBlockAndUpdate(dock.relative(AISLE, n),
                    WareworksBlocks.WAREHOUSE_RAIL.getDefaultState().setValue(WarehouseRailBlock.AXIS, AISLE.getAxis()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));

        BranchLayout layout = layout(dock);
        requireAt(layout.rackPos(STATION), dock.offset(STATION_REL), "the station");
        requireAt(layout.rackPos(INPUT), dock.offset(INPUT_REL), "the input");
        level.setBlockAndUpdate(layout.rackPos(STATION), WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, inward(layout, STATION)));
        level.setBlockAndUpdate(layout.rackPos(INPUT), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, inward(layout, INPUT)));
        level.setBlockAndUpdate(layout.rackPos(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, inward(layout, TERMINAL)));
        level.setBlockAndUpdate(layout.rackPos(BAY), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, layout.sideDirection(BAY.side())));
        for (RackPosition rack : List.of(EMPTIES, DIRT_STORE)) {
            Direction outward = layout.sideDirection(rack.side());
            level.setBlockAndUpdate(chestOf(layout, rack),
                    Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, outward.getOpposite()));
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                    .setValue(WarehouseInterfaceBlock.FACING, outward));
        }
        // Empty buckets in stock: the bucket route could serve the line, and must not.
        insertInto(level, chestOf(layout, EMPTIES), new ItemStack(Items.BUCKET, EMPTY_BUCKETS));
        insertInto(level, chestOf(layout, DIRT_STORE), new ItemStack(Items.DIRT, DIRT_STOCK));
        if (bay(level, dock).fill(new FluidStack(Fluids.WATER, BAY_MB), false) != BAY_MB)
            throw new VisualTestException("the bay refused the water");

        // The player's machine: the dirt drops from the station into the Basin, the water is pumped out of the
        // station's back face and piped into the Basin, the Basin's spout pours the mud into the Input below it.
        level.setBlockAndUpdate(dock.offset(PILLAR_LOW), AllBlocks.ANDESITE_CASING.getDefaultState());
        level.setBlockAndUpdate(dock.offset(DIRT_FUNNEL), AllBlocks.BRASS_FUNNEL.getDefaultState()
                .setValue(AbstractDirectionalFunnelBlock.FACING, Direction.SOUTH).setValue(FunnelBlock.EXTRACTING, true));
        level.setBlockAndUpdate(dock.offset(BASIN), AllBlocks.BASIN.getDefaultState().setValue(BasinBlock.FACING,
                Direction.SOUTH));
        level.setBlockAndUpdate(dock.offset(PUMP), AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        placePipes(level, dock);
        level.setBlockAndUpdate(dock.offset(MIXER), AllBlocks.MECHANICAL_MIXER.getDefaultState());
        level.setBlockAndUpdate(dock.offset(MIXER_COG), AllBlocks.COGWHEEL.getDefaultState()
                .setValue(CogWheelBlock.AXIS, Direction.Axis.Y));
        // Last, as in StationTankGameTests#placePumpLine: the pump starts with everything in place.
        level.setBlockAndUpdate(dock.offset(PUMP_COG), AllBlocks.COGWHEEL.getDefaultState()
                .setValue(CogWheelBlock.AXIS, Direction.Axis.X));
    }

    /**
     * The pipes with exactly the two connections of their path: a pipe placed beside a single neighbour opens the side
     * opposite to it and keeps it, which leaves an open end that pours the water into the world (see fluidpattern).
     */
    private static void placePipes(ServerLevel level, BlockPos dock) {
        BlockPos previous = PUMP;
        for (int i = 0; i < PIPES.size(); i++) {
            BlockPos pipe = PIPES.get(i);
            BlockPos next = i + 1 < PIPES.size() ? PIPES.get(i + 1) : BASIN;
            BlockState state = AllBlocks.FLUID_PIPE.getDefaultState();
            for (Direction side : Direction.values())
                state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), false);
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(towards(pipe, previous)), true)
                    .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(towards(pipe, next)), true);
            level.setBlock(dock.offset(pipe), state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            previous = pipe;
        }
    }

    private static Direction towards(BlockPos from, BlockPos to) {
        Direction direction = Direction.fromDelta(to.getX() - from.getX(), to.getY() - from.getY(),
                to.getZ() - from.getZ());
        if (direction == null)
            throw new VisualTestException(to + " is not next to " + from);
        return direction;
    }

    private static void requireAt(BlockPos actual, BlockPos expected, String what) {
        if (!actual.equals(expected))
            throw new VisualTestException(what + " would stand at " + actual + ", the machine expects " + expected);
    }

    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!filtersSet) {
            // A funnel's inventory cache needs a few ticks: the filter is set one poll after it stands.
            FilteringBehaviour behaviour = BlockEntityBehaviour.get(level, dock.offset(DIRT_FUNNEL),
                    FilteringBehaviour.TYPE);
            if (behaviour == null)
                throw new VisualTestException("the dirt funnel has no filter slot");
            behaviour.setFilter(new ItemStack(Items.DIRT));
            filtersSet = true;
        }
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (controller == null || crane == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked() && !crane.hasTank()
                && controller.inputStations().size() == 1 && controller.productionStations().size() == 1
                && controller.countOf(BUCKET) == EMPTY_BUCKETS && controller.countOf(DIRT) == DIRT_STOCK
                && controller.fluidStockIndex().count(WATER) == BAY_MB;
    }

    private static void equipPlayer(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        BlockPos above = context.origin().above(4);
        player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5, player.getYRot(),
                player.getXRot());
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.getInventory().clearContent();
        player.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack());
        player.getInventory().setItem(HOTBAR_DIRT, new ItemStack(Items.DIRT));
        player.getInventory().setItem(HOTBAR_MUD, new ItemStack(Items.MUD));
        player.getInventory().setItem(HOTBAR_WATER, new ItemStack(Items.WATER_BUCKET));
        player.getInventory().setItem(HOTBAR_TANK, WareworksItems.CRANE_FLUID_TANK.asStack());
        player.getInventory().setItem(HOTBAR_WRENCH, AllItems.WRENCH.asStack());
        player.getInventory().selected = 8;
        player.inventoryMenu.broadcastChanges();
    }

    // --- screens and client state -----------------------------------------------------------------------------------

    private static void openStationScreen(MinecraftServer server, VisualContext context) {
        if (!station(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
            throw new VisualTestException("the production station screen could not be opened");
    }

    private static void openTerminalScreen(MinecraftServer server, VisualContext context) {
        if (!terminal(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
            throw new VisualTestException("the terminal screen could not be opened");
    }

    private static WarehouseProductionScreen productionScreen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseProductionScreen screen)
            return screen;
        throw new VisualTestException("the production screen is not open (screen: " + context.minecraft().screen + ")");
    }

    private static void closeScreen(VisualContext context) {
        LocalPlayer player = context.minecraft().player;
        if (player != null)
            player.closeContainer();
    }

    private static StackerCraneBlockEntity clientDock(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin()) instanceof StackerCraneBlockEntity crane))
            throw new VisualTestException("the client has no dock at " + context.origin());
        return crane;
    }

    private static WarehouseProductionBlockEntity clientStation(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(STATION_REL))
                instanceof WarehouseProductionBlockEntity station))
            throw new VisualTestException("the client has no production station");
        return station;
    }

    // --- positions and block entities -------------------------------------------------------------------------------

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static Direction inward(BranchLayout layout, RackPosition rack) {
        return layout.sideDirection(rack.side()).getOpposite();
    }

    private static BlockPos chestOf(BranchLayout layout, RackPosition rack) {
        return layout.rackPos(rack).relative(layout.sideDirection(rack.side()));
    }

    private static StackerCraneBlockEntity dock(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is missing");
        return crane;
    }

    private static WarehouseControllerBlockEntity controller(ServerLevel level, BlockPos dock) {
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        if (controller == null)
            throw new VisualTestException("the controller of the aisle is missing");
        return controller;
    }

    private static WarehouseProductionBlockEntity station(ServerLevel level, BlockPos dock) {
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.getNullable(level,
                dock.offset(STATION_REL));
        if (station == null)
            throw new VisualTestException("the production station is missing");
        return station;
    }

    private static WarehouseTerminalBlockEntity terminal(ServerLevel level, BlockPos dock) {
        WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(level,
                layout(dock).rackPos(TERMINAL));
        if (terminal == null)
            throw new VisualTestException("the terminal is missing");
        return terminal;
    }

    private static FluidBayBlockEntity bay(ServerLevel level, BlockPos dock) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(BAY));
        if (bay == null)
            throw new VisualTestException("the fluid bay is missing");
        return bay;
    }

    private static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos pos) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, pos);
        if (motor == null)
            throw new VisualTestException("the creative motor at " + pos + " is missing");
        return motor;
    }

    /** Millibuckets of water in the tanks of the block at {@code pos}. */
    private static long water(ServerLevel level, BlockPos pos) {
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        long total = 0;
        if (handler != null)
            for (int tank = 0; tank < handler.getTanks(); tank++)
                if (handler.getFluidInTank(tank).getFluid() == Fluids.WATER)
                    total += handler.getFluidInTank(tank).getAmount();
        return total;
    }

    private static void insertInto(ServerLevel level, BlockPos pos, ItemStack stack) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null)
            throw new VisualTestException("no item handler at " + pos);
        ItemStack rest = ItemHandlerHelper.insertItem(handler, stack.copy(), false);
        if (!rest.isEmpty())
            throw new VisualTestException("the inventory at " + pos + " refused " + rest);
    }

    // =================================================================================================================
    // the per-frame check
    // =================================================================================================================

    /**
     * The check of every rendered frame (render thread, which is the client thread): before the block entities are
     * drawn it clears the dock's draw record; after they are drawn, if the crane drew its tank this frame
     * ({@link StackerCraneBlockEntity#lastDrawnTank()}), what it drew must equal the level
     * {@link TankFillAnimation#shownMb} gives for the client's synced state at the frame's partial tick, the fluid in
     * the window must be the tank's (or, while pumping into an empty tank, the bay's), and a dock without a tank must
     * draw none. A frame in which the crane is outside the view draws nothing and is only counted.
     */
    private final class TankFrameWatch {
        private static final int MAX_LOGGED = 20;
        private final Consumer<RenderLevelStageEvent> listener = this::onStage;
        private boolean running;
        @Nullable
        private String failure;
        @Nullable
        private DrawnTank last;
        private int logged;
        private long frames;
        private long checkedDraws;
        private long pumpingDraws;
        private long pouringDraws;
        private long emptyDraws;
        /** Frames compared with the frame before them for a level that never jumps (review fix, final wave). */
        private long continuityChecks;
        /** The previous checked frame of a crane with a tank, or {@code null}. */
        @Nullable
        private Frame previous;

        /** One checked frame: what it drew, in which phase, when, and how far one tick of its transfer moves. */
        private record Frame(int shownMb, CranePhase phase, boolean pumping, boolean pouring, long gameTime,
                             float partial, int stepMb) {
        }

        void start(VisualContext context) {
            if (!running)
                NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
            running = true;
            previous = null;
        }

        void stop() {
            if (running)
                NeoForge.EVENT_BUS.unregister(listener);
            running = false;
            ClientLevel level = Minecraft.getInstance().level;
            BlockPos dock = origin;
            if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
                crane.stopDrawn();
        }

        void check() {
            if (failure != null)
                throw new VisualTestException(failure);
        }

        @Nullable
        DrawnTank last() {
            return last;
        }

        /** Whether the last frame that drew the crane drew a tank with a level {@code expected} accepts. */
        boolean lastMatches(IntPredicate expected) {
            check();
            DrawnTank drawn = last;
            return drawn != null && drawn.drawn() && expected.test(drawn.shownMb());
        }

        boolean lastDrawnNothing() {
            check();
            DrawnTank drawn = last;
            return drawn != null && !drawn.drawn();
        }

        long checkedDraws() {
            return checkedDraws;
        }

        long pumpingDraws() {
            return pumpingDraws;
        }

        long pouringDraws() {
            return pouringDraws;
        }

        String summary() {
            return frames + " frames, " + checkedDraws + " tank draws checked (" + pumpingDraws + " while pumping, "
                    + pouringDraws + " while pouring, " + emptyDraws + " without a tank), " + continuityChecks
                    + " compared with the frame before";
        }

        private void onStage(RenderLevelStageEvent event) {
            if (!running || failure != null)
                return;
            try {
                if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES)
                    beforeBlockEntities();
                else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)
                    afterBlockEntities(event);
            } catch (RuntimeException error) {
                fail("the frame check threw " + error);
                LOGGER.error(PREFIX + TAG + "the frame check threw", error);
            }
        }

        @Nullable
        private StackerCraneBlockEntity crane() {
            ClientLevel level = Minecraft.getInstance().level;
            BlockPos dock = origin;
            if (level == null || dock == null || !(level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane))
                return null;
            return crane;
        }

        private void beforeBlockEntities() {
            StackerCraneBlockEntity crane = crane();
            if (crane != null)
                crane.resetDrawn();
        }

        private void afterBlockEntities(RenderLevelStageEvent event) {
            StackerCraneBlockEntity crane = crane();
            ClientLevel level = Minecraft.getInstance().level;
            if (crane == null || level == null)
                return;
            frames++;
            DrawnTank drawn = crane.lastDrawnTank();
            if (drawn == null)
                return;
            last = drawn;
            checkedDraws++;
            if (drawn.gameTime() != level.getGameTime())
                fail("the tank was drawn at game time " + drawn.gameTime() + ", the client is at " + level.getGameTime());
            if (!crane.hasTank()) {
                previous = null;
                emptyDraws++;
                if (drawn.drawn())
                    fail("a dock without a tank drew one: " + drawn);
                return;
            }
            if (!drawn.drawn()) {
                previous = null;
                fail("a dock with a tank drew none (frame " + frames + ")");
                return;
            }
            CraneTank tank = crane.tank();
            Optional<FluidKey> fluid = tank.fluid();
            int saved = tank.millibuckets();
            Optional<CraneJobSummary> job = crane.goggleInfo().job().filter(summary -> summary.type().carriesFluid());
            CranePhase phase = crane.craneState().phase();
            boolean pumping = job.isPresent() && phase == CranePhase.PICK && job.get().pumpsAtPick();
            boolean pouring = job.isPresent() && phase == CranePhase.DROP && fluid.isPresent();
            int jobMb = pumping ? job.get().amount()
                    : pouring ? TankFillAnimation.pouredMb(saved, crane.clientPourPreviewMb()) : 0;
            float partialTick = crane.clientPhaseClockRuns()
                    ? event.getPartialTick().getGameTimeDeltaPartialTick(false) : 0.0F;
            int expected = TankFillAnimation.shownMb(saved, jobMb, pumping, pouring, crane.clientPhaseTicks(),
                    crane.clientTransferStartTicks(), WareworksConfig.transferTicks(), partialTick);
            Optional<FluidKey> expectedFluid = fluid.isPresent() || !pumping ? fluid
                    : FluidContainers.contents(ItemKey.of(job.get().item())).map(FluidContainers.Contents::fluid);
            if (pumping)
                pumpingDraws++;
            if (pouring)
                pouringDraws++;
            if (drawn.shownMb() != expected || !Optional.ofNullable(drawn.fluid()).equals(expectedFluid))
                fail("frame " + frames + " drew " + drawn + ", the synced state gives " + expected + " mB of "
                        + expectedFluid + " (saved " + saved + " mB, phase " + phase + ", job " + job + ", phase ticks "
                        + crane.clientPhaseTicks() + ", partial " + partialTick + ")");
            int transferTicks = Math.max(1, WareworksConfig.transferTicks());
            Frame frame = new Frame(drawn.shownMb(), phase, pumping, pouring, level.getGameTime(), partialTick,
                    (jobMb + transferTicks - 1) / transferTicks);
            checkContinuity(previous, frame);
            previous = frame;
        }

        /**
         * The rule the comparison above cannot see, since it repeats the renderer's own sum: frame to frame the drawn
         * level only rises while the crane pumps and only falls while it pours, and the first frame after a transfer
         * stands where the last animated frame stood, give or take what one transfer tick moves (the synced amount is
         * the animation's end value). Frames are compared only forwards in time (a frozen tick keeps one partial tick).
         */
        private void checkContinuity(@Nullable Frame before, Frame now) {
            if (before == null)
                return;
            double elapsed = (now.gameTime() - before.gameTime()) + (double) (now.partial() - before.partial());
            if (elapsed < 0.0)
                return;
            continuityChecks++;
            boolean samePhase = now.phase() == before.phase();
            if (samePhase && before.pumping() && now.pumping() && now.shownMb() < before.shownMb())
                fail("frame " + frames + ": the level fell from " + before.shownMb() + " to " + now.shownMb()
                        + " mB while the crane pumps");
            else if (samePhase && before.pouring() && now.pouring() && now.shownMb() > before.shownMb())
                fail("frame " + frames + ": the level rose from " + before.shownMb() + " to " + now.shownMb()
                        + " mB while the crane pours");
            else if (!samePhase && (before.pumping() || before.pouring())) {
                long allowed = (long) Math.ceil(before.stepMb() * Math.max(1.0, elapsed)) + 1L;
                if (Math.abs(now.shownMb() - before.shownMb()) > allowed)
                    fail("frame " + frames + ": the level jumped from " + before.shownMb() + " to " + now.shownMb()
                            + " mB when the " + before.phase() + " phase ended (at most " + allowed + " allowed)");
            }
        }

        private void fail(String message) {
            if (failure == null)
                failure = message;
            if (logged++ < MAX_LOGGED)
                LOGGER.error(PREFIX + TAG + "frame check: {}", message);
        }
    }
}
