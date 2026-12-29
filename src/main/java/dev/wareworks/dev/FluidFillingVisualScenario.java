package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.fluids.transfer.GenericItemFilling;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;

import dev.wareworks.client.gui.FluidFillingScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidFillingMenu;
import dev.wareworks.content.station.FluidFillingScreenState.Status;
import dev.wareworks.content.station.FluidFillingStationBlock;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.content.station.FluidFillingStationBlockEntity.FillRecord;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.port.FillingQueue;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Scenario "fillingstation" (ADR-095): the <b>Fluid Filling Station</b> as a player uses it, in its own world
 * {@value #WORLD_FOLDER}.
 * <p>
 * An aisle facing north with a tank crane on a creative motor (the Crane Fluid Tank fitted on the server before the
 * baseline), a copper water bay (8000 mB) and a copper lava bay (4000 mB), and the station at rack (3, level 1, RIGHT).
 * Every step the player takes is a real click: the station's screen opened with an empty hand ({@link RealClicks}),
 * the search field clicked and "wat" typed through the screen's {@code charTyped}, the water cell clicked
 * ({@link ScreenInput#fillingFluidCell}), and the containers carried into the input slot and the filled ones out of
 * the output slot as a player does without Shift: a left click picks a stack up, a second one puts it down
 * ({@link ScreenInput#hotbarSlot}, {@link ScreenInput#menuSlot}; no method there can hold Shift).
 * <p>
 * Three buckets go in; one tank trip of exactly 3000 mB fills them, and the ticks are frozen seven ticks after the pour,
 * while the renderer draws the stream into the first bucket: a shot from the aisle and one at the grate
 * ({@code fillingstation-stream}), and the station's own draw record must have drawn the stream with an empty bucket on
 * the grate in several frames. The three water buckets are taken out, four glass bottles go in and one trip of 1000 mB
 * fills them. Then a real wrench click takes the tank out of the dock, four more bottles go in, and the screen shows the
 * red "no tank crane" reason in English and German, as do the goggles.
 * <p>
 * On <b>every server tick</b> ({@link ServerTickWatch}) the item census of the scene <b>with the player</b> (so a click
 * that carries a container between the player and the station moves nothing) and {@link SceneFluidCensus} match one
 * ledger. A pour is the one change: each new {@link FillRecord} declares its containers as turned from empty to filled,
 * and for a container a fluid census cannot see into (a water bottle, {@link FluidContainers}) the fluid it took as
 * gone: 250 mB per bottle. A bucket's 1000 mB stay counted in the bucket. No crane job is ever a {@code FILL}, and the
 * crane's head never holds an item.
 * <p>
 * Grep {@code fillingstation: ALL CHECKS PASSED in English and German}.
 */
public final class FluidFillingVisualScenario implements VisualScenario {
    public static final String NAME = "fillingstation";

    private static final String WORLD_FOLDER = "wareworks_visual_fillingstation";
    private static final String TAG = NAME + ": ";

    private static final Direction AISLE = Direction.NORTH;
    private static final int RAILS = 6;
    private static final int CRANE_RPM = 128;

    private static final RackPosition WATER_BAY = RackPosition.of(1, 0, Side.LEFT);
    private static final RackPosition LAVA_BAY = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition STATION = RackPosition.of(3, 1, Side.RIGHT);
    // Relative to the dock block: the right rack wall is x = 1, rack position n at z = -n, level l at y = l.
    private static final BlockPos STATION_REL = new BlockPos(1, 1, -3);

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final int WATER_MB = 8000;
    private static final int LAVA_MB = 4000;
    private static final int BUCKETS = 3;
    private static final int BOTTLES = 4;
    private static final int BUCKET_MB = 1000;
    private static final int BOTTLE_MB = 250;
    private static final String SEARCH = "wat";

    private static final int HOTBAR_WRENCH = 0;
    private static final int HOTBAR_BUCKETS = 1;
    private static final int HOTBAR_BOTTLES = 2;
    private static final int HOTBAR_MORE_BOTTLES = 3;
    /** The empty hotbar slots the three water buckets are put down in, one each. */
    private static final int[] HOTBAR_FILLED = {5, 6, 7};
    /** {@code RequesterVisualScenario#takeAnEmptyHand}'s slot. */
    private static final int HOTBAR_EMPTY = 8;

    private static final int CLEAR_MARGIN = 6;
    private static final int CLEAR_HEIGHT = 8;
    private static final int SCENE_READY_TIMEOUT_TICKS = 2400;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int MOMENT_TIMEOUT_TICKS = 3000;
    private static final int TRIP_TIMEOUT_TICKS = 3000;
    private static final int SETTLE_TICKS = 6;
    /** The tick of the pour's first cycle the moment freezes at: the stream runs from tick 0 to 14. */
    private static final int STREAM_SHOWN_TICK = 7;
    /** Frames that must draw the stream at the frozen moment. */
    private static final int STREAM_FRAMES = 3;
    private static final long RUN_TIMEOUT_MILLIS = 10L * 60L * 1000L;

    private static final double DOCK_TOP = WarehouseRailBlock.HEIGHT_PIXELS / 16.0;
    private static final Vec3 DOCK_STRIP = new Vec3(0.88, DOCK_TOP, 0.5);
    private static final Vec3 DOCK_CLICK_EYE = new Vec3(2.6, 2.8, 0.0);
    /** Above the station's top face, a little towards the player's side. */
    private static final Vec3 STATION_CLICK_EYE = new Vec3(1.2, 1.5, 0.2);

    private static final CameraView HALL = CameraView.of("hall", 6.0, 4.5, 2.0, 1.0, 1.0, -3.0);
    /** From the aisle behind the controller: the crane at the station. */
    private static final CameraView AISLE_VIEW = CameraView.of("aisle", -1.4, 3.2, 1.2, 0.8, 1.4, -2.6);
    /** In front of the open chamber on the player's side (east): the container under the nozzle. */
    private static final CameraView AT_GRATE = CameraView.of("grate", 3.3, 1.95, -2.5, 1.78, 1.4, -2.5);
    /** At the station's top face, which has no value box. */
    private static final CameraView STATION_GOGGLES = CameraView.of("goggles-station", 2.8, 3.2, -1.3, 1.6, 2.0,
            -2.4);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, POURING, STREAM
    }

    private final VisualLanguage language = new VisualLanguage(1200, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile UUID playerId;
    private volatile Map<ItemKey, Long> expectedItems = Map.of();
    private volatile Map<FluidKey, Long> expectedFluid = Map.of();
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    private volatile Moment armed = Moment.NONE;
    private volatile Moment reached = Moment.NONE;
    @Nullable
    private CranePhase trackedPhase;
    private long phaseSince;
    /** The last pour the ledger has declared (server thread). */
    private FillRecord seenFill = FillRecord.NONE;
    /** The last pour when the moment was armed: the moment waits for a newer one. */
    private volatile FillRecord fillBeforeArm = FillRecord.NONE;
    private final Set<UUID> deliverJobs = new HashSet<>();
    private volatile int pours;
    private volatile int containersFilled;
    private volatile long vanishedMb;
    private volatile long streamFrames;
    private volatile String englishReason = "";
    private volatile String englishHeader = "";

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fillingstation run"))
                .server(TAG + "clear the area and place the motor", this::placeMotor)
                .server(TAG + "build the aisle, the bays and the filling station; fit the crane's tank", this::buildScene)
                .serverUntil(TAG + "wait until the warehouse knows the station and both bays",
                        this::sceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "the player flies and wears goggles, with buckets, bottles and a wrench",
                        FluidFillingVisualScenario::equipPlayer)
                .server(TAG + "take the baseline with the player and start the per-tick ledger", this::startLedger);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(HALL, NAME);
        if (pass != VisualPass.FLYWHEEL)
            return;
        selectAct(script);
        bucketAct(script);
        takeOutAct(script);
        bottleAct(script);
        noTankAct(script);
        script.server(TAG + "stop the per-tick ledger and check the run saw every pour", this::finishLedger)
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in "
                        + "English and German (the screen opened with a real click, '{}' typed into its search left "
                        + "the water cell, a click on it selected water; {} buckets carried into the input were filled "
                        + "by one tank trip of {} mB, the stream drawn into the bucket in {} frames at the frozen "
                        + "moment; the water buckets carried out; {} glass bottles filled by one trip of {} mB; a "
                        + "wrench took the tank out and the screen and the goggles named the missing tank crane in "
                        + "red; item and fluid ledger with the player exact on every tick over {} pours of {} "
                        + "containers, {} mB gone into bottles, no FILL job, nothing in the head)", SEARCH, BUCKETS,
                        BUCKETS * BUCKET_MB, streamFrames, BOTTLES, BOTTLES * BOTTLE_MB, pours, containersFilled,
                        vanishedMb));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder("moment=" + reached);
        ClientLevel level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null) {
            if (level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
                status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                        .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                                + crane.tank().millibuckets() : "none");
            if (level.getBlockEntity(dock.offset(STATION_REL)) instanceof FluidFillingStationBlockEntity station)
                status.append(" station: selected=").append(station.selectedFluid().map(FluidKey::toString)
                                .orElse("none")).append(" status=").append(station.shownStatus())
                        .append(" fill=").append(station.lastFill().count());
        }
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- act 1: the screen, the search, the water cell ----------------------------------------------------------------

    private void selectAct(VisualScript script) {
        openScreen(script, "to pick a fluid");
        script.until(TAG + "the screen lists both fluids of the stock", context -> screen(context).shownFluids()
                        .size() == 2, SYNC_TIMEOUT_TICKS)
                .client(TAG + "click into the search field", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.fillingSearch(screen(context))))
                .until(TAG + "the search field has the focus", context -> screen(context).searchBox().isFocused(),
                        SYNC_TIMEOUT_TICKS)
                .client(TAG + "type '" + SEARCH + "'", context -> {
                    FluidFillingScreen screen = screen(context);
                    for (char c : SEARCH.toCharArray())
                        screen.charTyped(c, 0);
                })
                .client(TAG + "CHECK the search leaves only water", context -> {
                    FluidFillingScreen screen = screen(context);
                    if (!screen.searchBox().getValue().equals(SEARCH) || screen.shownFluids().size() != 1
                            || !screen.shownFluids().getFirst().fluid().equals(WATER))
                        throw new VisualTestException("the search '" + screen.searchBox().getValue() + "' shows "
                                + screen.shownFluids());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS typing '{}' into the search field leaves only the water "
                            + "cell ({} mB stored)", SEARCH, screen.shownFluids().getFirst().storedMb());
                })
                .client(TAG + "rest the cursor on the title", FluidFillingVisualScenario::restCursor)
                .shotWithGui("fillingstation-search")
                .client(TAG + "click the water cell", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.fillingFluidCell(screen(context), 0)))
                .serverUntil(TAG + "wait until the station fills with water", (server, context) -> {
                    check();
                    return station(server.overworld(), context.origin()).selectedFluid().equals(Optional.of(WATER));
                }, SYNC_TIMEOUT_TICKS)
                .until(TAG + "the screen shows water selected",
                        context -> screen(context).selectedFluid().equals(Optional.of(WATER)), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the click selected water and ordered nothing", (server, context) -> {
                    FluidFillingStationBlockEntity station = station(server.overworld(), context.origin());
                    if (station.pendingMb() != 0)
                        throw new VisualTestException("selecting water with no container ordered "
                                + station.pendingMb() + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click on the water cell selected water; with no "
                            + "container nothing is ordered");
                });
    }

    // --- act 2: three buckets, one trip, the stream ---------------------------------------------------------------

    private void bucketAct(VisualScript script) {
        arm(script, Moment.POURING);
        carryIn(script, HOTBAR_BUCKETS, "the three buckets", Items.BUCKET, BUCKETS);
        script.server(TAG + "CHECK the buckets owe one trip of " + (BUCKETS * BUCKET_MB) + " mB", (server, context) -> {
                    FluidFillingStationBlockEntity station = station(server.overworld(), context.origin());
                    if (station.pendingMb() != BUCKETS * BUCKET_MB && station.lastFill() == fillBeforeArm)
                        throw new VisualTestException("three buckets owe " + station.pendingMb() + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS three buckets carried into the input with real clicks owe "
                            + "{} mB", station.pendingMb());
                })
                .client(TAG + "rest the cursor on the title", FluidFillingVisualScenario::restCursor)
                .shotWithGui("fillingstation-buckets");
        closeScreen(script);
        waitFrozen(script, Moment.POURING, "the crane pours into the station");
        script.shotFrom(AISLE_VIEW, "fillingstation-pouring");
        arm(script, Moment.STREAM);
        script.freeze(false);
        waitFrozen(script, Moment.STREAM, "the crane has poured and the stream runs into the first bucket");
        script.camera(AT_GRATE)
                .client(TAG + "forget what the station drew", context -> clientStation(context).forgetDrawn());
        ArmVisualScenario.untilOrFail(script, TAG + "the renderer draws the stream into a bucket",
                context -> clientStation(context).streamFramesDrawn() >= STREAM_FRAMES, SYNC_TIMEOUT_TICKS,
                context -> "the station drew " + clientStation(context).lastDrawnItem() + ", stream "
                        + clientStation(context).lastDrawnStream() + ", " + clientStation(context).streamFramesDrawn()
                        + " stream frames");
        script.client(TAG + "CHECK the stream was drawn into an empty bucket on the grate", context -> {
                    FluidFillingStationBlockEntity station = clientStation(context);
                    ItemStack drawn = station.lastDrawnItem();
                    if (drawn == null || !drawn.is(Items.BUCKET) || !station.lastDrawnStream())
                        throw new VisualTestException("at the frozen moment the station drew " + drawn + " with stream "
                                + station.lastDrawnStream());
                    streamFrames = station.streamFramesDrawn();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS at the frozen moment the renderer drew an empty bucket on "
                            + "the grate and the water stream into it in {} frames", streamFrames);
                })
                .shot("fillingstation-stream")
                .freeze(false)
                .serverUntil(TAG + "wait until the three water buckets are in the output and the crane rests",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            ItemStack output = station(level, context.origin()).slots()
                                    .getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
                            return output.is(Items.WATER_BUCKET) && output.getCount() == BUCKETS
                                    && craneResting(level, context.origin());
                        }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK one trip of exactly three buckets", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    int inBay = bay(level, context.origin(), WATER_BAY).millibuckets();
                    if (pours != 1 || containersFilled != BUCKETS || inBay != WATER_MB - BUCKETS * BUCKET_MB
                            || deliverJobs.size() != 1)
                        throw new VisualTestException("after the buckets: " + pours + " pours of " + containersFilled
                                + " containers, " + deliverJobs.size() + " trips, the bay holds " + inBay + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one tank trip filled the three buckets at once: the bay "
                            + "holds {} mB, the ledger is exact", inBay);
                });
    }

    // --- act 3: the water buckets out, one at a time --------------------------------------------------------------

    private void takeOutAct(VisualScript script) {
        openScreen(script, "to take the water buckets out");
        script.until(TAG + "the screen shows the water buckets in the output", context -> screen(context).getMenu()
                        .slots.get(FluidFillingMenu.OUTPUT_SLOT).getItem().is(Items.WATER_BUCKET), SYNC_TIMEOUT_TICKS)
                .client(TAG + "rest the cursor on the title", FluidFillingVisualScenario::restCursor)
                .shotWithGui("fillingstation-output");
        for (int i = 0; i < BUCKETS; i++) {
            int hotbar = HOTBAR_FILLED[i];
            script.client(TAG + "pick up a water bucket from the output", context -> ScreenInput.click(
                            context.minecraft(), ScreenInput.menuSlot(screen(context), FluidFillingMenu.OUTPUT_SLOT)))
                    .until(TAG + "the cursor holds one water bucket", context -> {
                        ItemStack carried = screen(context).getMenu().getCarried();
                        return carried.is(Items.WATER_BUCKET) && carried.getCount() == 1;
                    }, SYNC_TIMEOUT_TICKS)
                    .client(TAG + "put it down in hotbar slot " + hotbar, context -> ScreenInput.click(
                            context.minecraft(), ScreenInput.hotbarSlot(screen(context), hotbar)))
                    .until(TAG + "the cursor is empty", context -> screen(context).getMenu().getCarried().isEmpty(),
                            SYNC_TIMEOUT_TICKS);
        }
        script.serverUntil(TAG + "wait until the server has the three water buckets in the hotbar",
                        (server, context) -> {
                            check();
                            ServerPlayer player = context.serverPlayer(server);
                            for (int hotbar : HOTBAR_FILLED)
                                if (!player.getInventory().getItem(hotbar).is(Items.WATER_BUCKET))
                                    return false;
                            return station(server.overworld(), context.origin()).slots()
                                    .getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).isEmpty();
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the water buckets came out by real clicks", (server, context) -> {
                    check();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS three real pick-up and put-down clicks carried the water "
                            + "buckets from the output into the hotbar; the ledger is exact");
                });
        closeScreen(script);
    }

    // --- act 4: four bottles, 1000 mB ------------------------------------------------------------------------------

    private void bottleAct(VisualScript script) {
        openScreen(script, "to put bottles in");
        carryIn(script, HOTBAR_BOTTLES, "four glass bottles", Items.GLASS_BOTTLE, BOTTLES);
        closeScreen(script);
        script.serverUntil(TAG + "wait until four water bottles are in the output and the crane rests",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            ItemStack output = station(level, context.origin()).slots()
                                    .getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
                            return !output.isEmpty() && ItemKey.of(output).equals(waterBottle()) && output.getCount() == BOTTLES
                                    && craneResting(level, context.origin());
                        }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK one trip of 1000 mB filled the four bottles", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    int inBay = bay(level, context.origin(), WATER_BAY).millibuckets();
                    int expectedBay = WATER_MB - BUCKETS * BUCKET_MB - BOTTLES * BOTTLE_MB;
                    if (pours != 2 || containersFilled != BUCKETS + BOTTLES || inBay != expectedBay
                            || vanishedMb != BOTTLES * BOTTLE_MB || deliverJobs.size() != 2)
                        throw new VisualTestException("after the bottles: " + pours + " pours of " + containersFilled
                                + " containers in " + deliverJobs.size() + " trips, " + vanishedMb
                                + " mB into bottles, the bay holds " + inBay + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one trip of {} mB filled four glass bottles; the {} mB in "
                            + "them left the fluid count as declared, the bay holds {} mB", BOTTLES * BOTTLE_MB,
                            vanishedMb, inBay);
                });
    }

    // --- act 5: the tank taken out, the red reason ----------------------------------------------------------------

    private void noTankAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WRENCH, "the wrench",
                stack -> stack.is(AllItems.WRENCH.get()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, new ArmVisualScenario.Click("the dock with the wrench", BlockPos.ZERO,
                Direction.UP, DOCK_STRIP, DOCK_CLICK_EYE));
        script.serverUntil(TAG + "wait until the dock has no tank", (server, context) -> {
                    check();
                    return !dock(server.overworld(), context.origin()).hasTank();
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the empty tank came out into the inventory", (server, context) -> {
                    check();
                    int tanks = 0;
                    boolean keepsFluid = false;
                    for (ItemStack stack : context.serverPlayer(server).getInventory().items)
                        if (stack.is(WareworksItems.CRANE_FLUID_TANK.get())) {
                            tanks += stack.getCount();
                            keepsFluid |= CraneFluidTankItem.content(stack).isPresent();
                        }
                    if (tanks != 1 || keepsFluid)
                        throw new VisualTestException("the take-out gave " + tanks + " tank(s), keeping fluid "
                                + keepsFluid);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real wrench click took the empty tank out of the dock "
                            + "into the inventory; the ledger with the player is exact");
                });
        openScreen(script, "to put more bottles in");
        carryIn(script, HOTBAR_MORE_BOTTLES, "four more glass bottles", Items.GLASS_BOTTLE, BOTTLES);
        reasonShot(script, "fillingstation-no-tank", "en_us");
        closeScreen(script);
        // The bottles wait on the grate: the next of the input stands under the nozzle.
        script.shotFrom(AT_GRATE, "fillingstation-waiting");
        language.switchTo(script, TAG, "de_de");
        openScreen(script, "to read the reason in German");
        reasonShot(script, "fillingstation-no-tank-de", "de_de");
        closeScreen(script);
        stationGoggles(script, "fillingstation-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        stationGoggles(script, "fillingstation-goggles", "en_us");
    }

    private void reasonShot(VisualScript script, String label, String code) {
        script.until(TAG + "the screen names the missing tank crane", context -> screen(context).shownState()
                        .status() == Status.NO_TANK_CRANE, SYNC_TIMEOUT_TICKS)
                .client(TAG + "CHECK the screen's reason in " + code, context -> {
                    FluidFillingScreen screen = screen(context);
                    String line = screen.statusLine().getString();
                    String expected = WareworksLang.translateDirect(WareworksLang.fluidFillingStatusKey(
                            Status.NO_TANK_CRANE)).getString();
                    if (!screen.statusIsProblem() || !line.equals(expected) || line.startsWith("wareworks."))
                        throw new VisualTestException("in " + code + " the status line says '" + line + "' (red "
                                + screen.statusIsProblem() + "), expected '" + expected + "'");
                    if (code.equals("en_us"))
                        englishReason = line;
                    else if (line.equals(englishReason))
                        throw new VisualTestException("'" + line + "' is no translation of '" + englishReason + "'");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS in {} the screen says in red: {}", code, line);
                })
                .client(TAG + "rest the cursor on the title", FluidFillingVisualScenario::restCursor)
                .shotWithGui(label);
    }

    private void stationGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, STATION_GOGGLES, label, pos -> pos.offset(STATION_REL),
                context -> clientStation(context).shownStatus() == Status.NO_TANK_CRANE, context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(STATION_REL));
                    String header = WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_FILLING_STATION)
                            .getString();
                    if (code.equals("en_us"))
                        englishHeader = header;
                    else if (header.isBlank() || header.equals(englishHeader))
                        throw new VisualTestException("'" + header + "' is no translation of '" + englishHeader + "'");
                    GoggleShots.requireLine(lines, header);
                    GoggleShots.requireLine(lines, WATER.hoverName().getString());
                    GoggleShots.requireLine(lines, WareworksLang.translateDirect(WareworksLang.fluidFillingStatusKey(
                            Status.NO_TANK_CRANE)).getString());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the station's goggles in {} show the fluid and the missing "
                            + "tank crane: {}", code, lines);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- screen helpers -------------------------------------------------------------------------------------------

    /** Opens the station's screen with a real right-click and an empty hand. */
    private void openScreen(VisualScript script, String why) {
        RequesterVisualScenario.takeAnEmptyHand(script);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, RealClicks.click("the filling station " + why, STATION_REL, Direction.UP,
                STATION_CLICK_EYE));
        script.until(TAG + "the filling station's screen is open",
                context -> context.minecraft().screen instanceof FluidFillingScreen, SYNC_TIMEOUT_TICKS);
    }

    /** Closes the open screen with the Escape key and takes the reach away again for the shots. */
    private void closeScreen(VisualScript script) {
        script.client(TAG + "close the screen with Escape",
                        context -> ScreenInput.key(context.minecraft(), GLFW.GLFW_KEY_ESCAPE))
                .until(TAG + "the screen is closed", context -> context.minecraft().screen == null,
                        SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
    }

    /**
     * Carries the stack of hotbar slot {@code hotbar} into the station's input with two real clicks (pick up, put
     * down) and waits until the server's input holds {@code count} of {@code item}.
     */
    private void carryIn(VisualScript script, int hotbar, String what, Item item, int count) {
        script.client(TAG + "pick up " + what + " from hotbar slot " + hotbar, context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.hotbarSlot(screen(context), hotbar)))
                .until(TAG + "the cursor holds " + what, context -> {
                    ItemStack carried = screen(context).getMenu().getCarried();
                    return carried.is(item) && carried.getCount() == count;
                }, SYNC_TIMEOUT_TICKS)
                .client(TAG + "put " + what + " down in the input slot", context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.menuSlot(screen(context), FluidFillingMenu.INPUT_SLOT)))
                .until(TAG + "the cursor is empty", context -> screen(context).getMenu().getCarried().isEmpty(),
                        SYNC_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the server has moved " + what + " out of the player's hands",
                        (server, context) -> {
                            check();
                            ServerPlayer player = context.serverPlayer(server);
                            return player.getInventory().getItem(hotbar).isEmpty()
                                    && player.containerMenu.getCarried().isEmpty();
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK " + what + " went into the input with real clicks", (server, context) -> {
                    check();
                    ServerPlayer player = context.serverPlayer(server);
                    if (!player.getInventory().getItem(hotbar).isEmpty() || !player.containerMenu.getCarried()
                            .isEmpty())
                        throw new VisualTestException("after carrying " + what + " the hotbar slot holds "
                                + player.getInventory().getItem(hotbar) + " and the cursor "
                                + player.containerMenu.getCarried());
                    // The per-tick ledger counts the player: the containers are in the station (or, filled, in
                    // its output), nowhere else.
                    ItemStack input = station(server.overworld(), context.origin()).slots()
                            .getStackInSlot(FluidFillingStationBlockEntity.INPUT);
                    if (!input.isEmpty() && (!input.is(item) || input.getCount() != count))
                        throw new VisualTestException("after carrying " + what + " the input holds " + input);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS two real clicks carried {} from the hotbar into the input "
                            + "slot", what);
                });
    }

    /** Puts the cursor on the screen's title, where no slot or cell shows a tooltip over the shot. */
    private static void restCursor(VisualContext context) {
        FluidFillingScreen screen = screen(context);
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 4, screen.getGuiTop() + 3));
    }

    private static FluidFillingScreen screen(VisualContext context) {
        if (context.minecraft().screen instanceof FluidFillingScreen screen)
            return screen;
        throw new VisualTestException("the filling station's screen is not open (screen: "
                + context.minecraft().screen + ")");
    }

    // --- the ledger -------------------------------------------------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        ServerPlayer player = context.serverPlayer(server);
        playerId = player.getUUID();
        expectedItems = SceneItemCensus.take(level, censusBox, player);
        expectedFluid = SceneFluidCensus.take(level, censusBox, expectedItems);
        if (expectedFluid.getOrDefault(WATER, 0L) != WATER_MB || expectedFluid.getOrDefault(LAVA, 0L) != LAVA_MB)
            throw new VisualTestException("the baseline lacks the bays' water or lava: "
                    + SceneFluidCensus.describe(expectedFluid));
        seenFill = station(level, context.origin()).lastFill();
        LOGGER.info(PREFIX + TAG + "baseline census with the player {} and {}", SceneItemCensus.describe(expectedItems),
                SceneFluidCensus.describe(expectedFluid));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Every server tick: no {@code FILL} job and nothing in the crane's head; a new pour declares its containers; the
     * item census with the player and the fluid census equal the ledger; then the armed moment, if reached, freezes the
     * ticks.
     */
    private void tick(MinecraftServer server) {
        if (!ledgerOn)
            return;
        ServerLevel level = server.overworld();
        BlockPos dock = origin;
        UUID id = playerId;
        if (dock == null || id == null || !SceneItemCensus.isFullyLoaded(level, censusBox))
            return;
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is gone");
        crane.currentJob().ifPresent(job -> {
            switch (job.type()) {
                case FILL -> throw new VisualTestException("the crane has a FILL job: " + job);
                case TANK_DELIVER -> deliverJobs.add(job.id());
                default -> {
                }
            }
        });
        if (!crane.heldItems().isEmpty())
            throw new VisualTestException("the crane's head holds " + crane.heldItems().entries());
        FluidFillingStationBlockEntity station = station(level, dock);
        FillRecord fill = station.lastFill();
        if (fill != seenFill && fill.count() > 0) {
            declarePour(level, fill);
            seenFill = fill;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null)
            throw new VisualTestException("the player has left");
        Map<ItemKey, Long> items = SceneItemCensus.take(level, censusBox, player);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        if (!items.equals(expectedItems) || !fluid.equals(expectedFluid))
            throw new VisualTestException("conservation violated: items " + SceneItemCensus.describe(items)
                    + " and fluid " + SceneFluidCensus.describe(fluid) + ", the ledger says "
                    + SceneItemCensus.describe(expectedItems) + " and " + SceneFluidCensus.describe(expectedFluid));

        long now = level.getGameTime();
        CranePhase phase = crane.craneState().phase();
        if (phase != trackedPhase) {
            trackedPhase = phase;
            phaseSince = now;
        }
        Moment moment = armed;
        boolean reachedNow = switch (moment) {
            // Half-way through the DROP phase of the delivery: the pour itself comes in the phase's last tick.
            case POURING -> crane.currentJob().filter(job -> job.type() == JobType.TANK_DELIVER).isPresent()
                    && phase == CranePhase.DROP && now - phaseSince >= Math.max(1, WareworksConfig.transferTicks() / 2);
            case STREAM -> fill.count() > 0 && fill != fillBeforeArm && now - fill.startGameTime() >= STREAM_SHOWN_TICK;
            case NONE -> false;
        };
        if (reachedNow) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): crane phase {} for {} ticks, tank {} mB, last pour "
                    + "of {} at {}", moment, now, phase, now - phaseSince, crane.tank().millibuckets(), fill.count(),
                    fill.startGameTime());
        }
    }

    /**
     * A pour turned {@code fill.count()} empty containers into filled ones; a filled container whose fluid a census
     * cannot see (a water bottle) takes its need out of the fluid count.
     */
    private void declarePour(ServerLevel level, FillRecord fill) {
        int count = fill.count();
        ItemKey empty = ItemKey.of(fill.emptyItem());
        ItemKey filled = ItemKey.of(fill.filledItem());
        FluidKey fluid = fill.fluid().orElseThrow(() -> new VisualTestException("a pour without a fluid: " + fill));
        Map<ItemKey, Long> items = SceneItemCensus.plus(SceneItemCensus.plus(expectedItems, empty, -count), filled,
                count);
        Map<FluidKey, Long> fluids = expectedFluid;
        long gone = 0L;
        if (FluidContainers.contentsOf(fill.filledItem()).isEmpty()) {
            int need = GenericItemFilling.getRequiredAmountForItem(level, fill.emptyItem().copy(),
                    fluid.toStack(FillingQueue.MAX_NEED_MB + 1));
            if (need < 1)
                throw new VisualTestException("a poured " + fill.emptyItem() + " needs " + need + " mB");
            gone = (long) need * count;
            fluids = SceneFluidCensus.plus(fluids, fluid, -gone);
        }
        expectedItems = items;
        expectedFluid = fluids;
        pours++;
        containersFilled += count;
        vanishedMb += gone;
        LOGGER.info(PREFIX + TAG + "ledger: a pour of {} x {} into {} ({} mB of {} out of the fluid count) at game time "
                + "{}", count, empty, filled, gone, fluid, fill.startGameTime());
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
    }

    private void arm(VisualScript script, Moment moment) {
        script.server(TAG + "arm the moment " + moment, (server, context) -> {
            reached = Moment.NONE;
            fillBeforeArm = station(server.overworld(), context.origin()).lastFill();
            armed = moment;
        });
    }

    /** Waits until the armed {@code moment} froze the ticks, on the server and on the client. */
    private void waitFrozen(VisualScript script, Moment moment, String what) {
        script.serverUntil(TAG + "wait until " + what + " and the ticks are frozen", (server, context) -> {
                    check();
                    return reached == moment;
                }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen moment " + moment,
                        context -> context.minecraft().level != null
                                && context.minecraft().level.tickRateManager().isFrozen(), SYNC_TIMEOUT_TICKS);
    }

    private void finishLedger(MinecraftServer server, VisualContext context) {
        ServerTickWatch running = watch;
        if (running == null)
            throw new VisualTestException("the per-tick watch is not running");
        running.check();
        running.stop();
        ledgerOn = false;
        watch = null;
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        ServerPlayer player = context.serverPlayer(server);
        Map<ItemKey, Long> items = SceneItemCensus.take(level, censusBox, player);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        long water = WATER_MB - (long) BOTTLES * BOTTLE_MB;
        if (!items.equals(expectedItems) || !fluid.equals(expectedFluid) || fluid.getOrDefault(WATER, 0L) != water
                || fluid.getOrDefault(LAVA, 0L) != LAVA_MB)
            throw new VisualTestException("the final census is " + SceneItemCensus.describe(items) + " / "
                    + SceneFluidCensus.describe(fluid) + ", the ledger says " + SceneItemCensus.describe(expectedItems)
                    + " / " + SceneFluidCensus.describe(expectedFluid));
        FluidFillingStationBlockEntity station = station(level, dock);
        ItemStack input = station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT);
        ItemStack output = station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
        if (pours != 2 || containersFilled != BUCKETS + BOTTLES || !input.is(Items.GLASS_BOTTLE)
                || input.getCount() != BOTTLES || output.getCount() != BOTTLES || streamFrames < STREAM_FRAMES)
            throw new VisualTestException("the run saw " + pours + " pours of " + containersFilled + " containers and "
                    + streamFrames + " stream frames; the station holds " + input + " and " + output);
        LOGGER.info(PREFIX + TAG + "CHECK PASS {} server ticks watched: {} pours in {} trips filled {} containers, {} "
                + "mB went into bottles; the final census {} / {} (water bay {} mB, lava bay {} mB)", running.ticks(),
                pours, deliverJobs.size(), containersFilled, vanishedMb, SceneItemCensus.describe(items),
                SceneFluidCensus.describe(fluid), bay(level, dock, WATER_BAY).millibuckets(),
                bay(level, dock, LAVA_BAY).millibuckets());
    }

    // --- build (server thread) ---------------------------------------------------------------------------------------

    private void placeMotor(MinecraftServer server, VisualContext context) {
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
    }

    private void buildScene(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, dock.below());
        if (motor == null)
            throw new VisualTestException("the creative motor is missing");
        motor.generatedSpeed.setValue(CRANE_RPM);
        level.setBlockAndUpdate(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int n = 1; n <= RAILS; n++)
            level.setBlockAndUpdate(dock.relative(AISLE, n),
                    WareworksBlocks.WAREHOUSE_RAIL.getDefaultState().setValue(WarehouseRailBlock.AXIS, AISLE.getAxis()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));
        dock(level, dock).setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());

        BranchLayout layout = layout(dock);
        if (!layout.rackPos(STATION).equals(dock.offset(STATION_REL)))
            throw new VisualTestException("the station would stand at " + layout.rackPos(STATION) + ", the cameras "
                    + "expect " + dock.offset(STATION_REL));
        for (RackPosition rack : List.of(WATER_BAY, LAVA_BAY))
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, layout.sideDirection(rack.side())));
        if (!bay(level, dock, WATER_BAY).setStoreFilter(new ItemStack(Items.WATER_BUCKET))
                || !bay(level, dock, LAVA_BAY).setStoreFilter(new ItemStack(Items.LAVA_BUCKET)))
            throw new VisualTestException("a bay refused its store filter");
        if (bay(level, dock, WATER_BAY).fill(new FluidStack(Fluids.WATER, WATER_MB), false) != WATER_MB
                || bay(level, dock, LAVA_BAY).fill(new FluidStack(Fluids.LAVA, LAVA_MB), false) != LAVA_MB)
            throw new VisualTestException("a bay refused its fluid");
        level.setBlockAndUpdate(layout.rackPos(STATION), WareworksBlocks.FLUID_FILLING_STATION.getDefaultState()
                .setValue(FluidFillingStationBlock.FACING, layout.sideDirection(STATION.side()).getOpposite()));
    }

    /** The warehouse knows the station and both bays' fluid, and the crane has its (empty) tank. */
    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        FluidFillingStationBlockEntity station = WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(level,
                dock.offset(STATION_REL));
        if (controller == null || crane == null || station == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked() && crane.hasTank()
                && crane.tank().isEmpty() && controller.fluidOutputStations().size() == 1
                && controller.fluidStockIndex().count(WATER) == WATER_MB
                && controller.fluidStockIndex().count(LAVA) == LAVA_MB && station.memberController().isPresent();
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
        player.getInventory().setItem(HOTBAR_WRENCH, AllItems.WRENCH.asStack());
        player.getInventory().setItem(HOTBAR_BUCKETS, new ItemStack(Items.BUCKET, BUCKETS));
        player.getInventory().setItem(HOTBAR_BOTTLES, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        player.getInventory().setItem(HOTBAR_MORE_BOTTLES, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        player.getInventory().selected = HOTBAR_EMPTY;
        player.inventoryMenu.broadcastChanges();
    }

    // --- positions and block entities ---------------------------------------------------------------------------------

    /** A water bottle's key, built late: the scenario class loads before the registries are bound. */
    private static ItemKey waterBottle() {
        return ItemKey.of(PotionContents.createItemStack(Items.POTION, Potions.WATER));
    }

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static boolean craneResting(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = dock(level, dock);
        return crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE && crane.tank().isEmpty();
    }

    private static StackerCraneBlockEntity dock(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is missing");
        return crane;
    }

    private static FluidFillingStationBlockEntity station(ServerLevel level, BlockPos dock) {
        FluidFillingStationBlockEntity station = WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(level,
                dock.offset(STATION_REL));
        if (station == null)
            throw new VisualTestException("the filling station is missing");
        return station;
    }

    private static FluidBayBlockEntity bay(ServerLevel level, BlockPos dock, RackPosition rack) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(rack));
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + rack + " is missing");
        return bay;
    }

    private static FluidFillingStationBlockEntity clientStation(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(STATION_REL))
                instanceof FluidFillingStationBlockEntity station))
            throw new VisualTestException("the client has no filling station");
        return station;
    }
}
