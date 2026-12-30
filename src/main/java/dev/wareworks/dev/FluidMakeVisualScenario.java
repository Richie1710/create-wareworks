package dev.wareworks.dev;

import static dev.wareworks.dev.ChocolateHallLayout.AISLE;
import static dev.wareworks.dev.ChocolateHallLayout.BURNER;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_BAY;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_ID;
import static dev.wareworks.dev.ChocolateHallLayout.MILK_BAY;
import static dev.wareworks.dev.ChocolateHallLayout.MILK_MB;
import static dev.wareworks.dev.ChocolateHallLayout.MIXER;
import static dev.wareworks.dev.ChocolateHallLayout.PER_RECIPE_MB;
import static dev.wareworks.dev.ChocolateHallLayout.PER_RUN_ITEMS;
import static dev.wareworks.dev.ChocolateHallLayout.RUN_MB;
import static dev.wareworks.dev.ChocolateHallLayout.bay;
import static dev.wareworks.dev.ChocolateHallLayout.burner;
import static dev.wareworks.dev.ChocolateHallLayout.chocolate;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucket;
import static dev.wareworks.dev.ChocolateHallLayout.controller;
import static dev.wareworks.dev.ChocolateHallLayout.crane;
import static dev.wareworks.dev.ChocolateHallLayout.heat;
import static dev.wareworks.dev.ChocolateHallLayout.layout;
import static dev.wareworks.dev.ChocolateHallLayout.maker;
import static dev.wareworks.dev.ChocolateHallLayout.milk;
import static dev.wareworks.dev.ChocolateHallLayout.milkFluid;
import static dev.wareworks.dev.ChocolateHallLayout.milkId;
import static dev.wareworks.dev.ChocolateHallLayout.overflowChocolate;
import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;

import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.FluidMakeRefusal;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidAmountValueBox;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.FluidStationGoggleSummary;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Scenario "fluidmake" (issue #84, ADR-098): a Fluid Output pulse that finds no stock starts production of its fluid,
 * in the chocolate hall of {@code fluidresult} ({@link ChocolateHallLayout}).
 * <p>
 * The chocolate pattern (4 sugar, 4 cocoa beans, 1000 mB of milk -> 1000 mB of chocolate) is written in the station's
 * screen with real clicks, as in {@code fluidresult}. A Fluid Output is placed from its item with a real click on a
 * casing pillar at the far end of the right wall (rack 10, level 1, plan P10); a pump on its north face draws it into an
 * empty Create Fluid Tank, a lever stands on its top. Its filter is set by a real click with a chocolate bucket (the
 * short click goes through Create's release path and is read back on the server). The chocolate bay is empty. Acts:
 * <ol>
 *   <li>the option off ("From stock only", the default): a lever pulse waits, the goggles say why, and no order is
 *       started for three rule intervals;</li>
 *   <li>the option set to "From stock, else make it" by use held on the filter box, Create's value board and a release
 *       on row 1 ({@link ScreenInput#valueBoardCell}, checked against the board's own coordinates); the server reads the
 *       option, the box's hover tip names the board. The pulse still waiting is then made by the rule pass, without a
 *       new pulse: exactly one order backed by the output's demand id;</li>
 *   <li>frozen moments of the mixer and of the crane carrying collected chocolate; the output's goggles "Being made"
 *       in English, German and Spanish;</li>
 *   <li>a save, quit and rejoin while the crane carries: on the first tick of the new server the same collect, the
 *       same order with nothing more credited, still backed by the same demand id;</li>
 *   <li>the made chocolate delivered once into the output's end tank;</li>
 *   <li>a second lever pulse starts exactly one order within two ticks (the pulse queue, not the rule pass), made and
 *       delivered once;</li>
 *   <li>the milk bay emptied (declared): a pulse is refused, the goggles say "Cannot be made" and name the milk
 *       (English, German), nothing is ordered for two rule intervals; the milk put back (declared) starts one order
 *       without a pulse, made and delivered once.</li>
 * </ol>
 * On <b>every server tick</b> from the filter click to the end ({@link ServerTickWatch}): milk, chocolate, sugar and
 * cocoa beans against one ledger (the Basin's spout buffer included), every order's {@code Produced} monotone, within
 * its amount and never above what the crane landed from the intake, every order a root of 1000 mB of chocolate backed
 * by the output's demand id and started only while orders are allowed, at most one such order open, the chocolate made
 * never above the millibuckets pulsed plus one whole run per order started (R9), no {@code FILL} job.
 * <p>
 * Grep {@code fluidmake: ALL CHECKS PASSED in English and German} and {@code [WareworksVisual] PASSED: 14 shots} (27
 * {@code fluidmake: CHECK PASS} lines).
 */
public final class FluidMakeVisualScenario implements VisualScenario {
    public static final String NAME = "fluidmake";

    private static final String WORLD_FOLDER = "wareworks_visual_fluidmake";
    private static final String TAG = NAME + ": ";

    // The output at the far end of the right wall, on a casing pillar (plan P10); its back face (east) is clicked.
    static final RackPosition OUTPUT = RackPosition.of(10, 1, Side.RIGHT);
    private static final BlockPos OUTPUT_REL = new BlockPos(1, 1, -10);
    private static final BlockPos OUTPUT_PILLAR = new BlockPos(1, 0, -10);
    /** On the output's north face, pushing north: it draws the released tank into the end tank. */
    private static final BlockPos OUTPUT_PUMP = new BlockPos(1, 1, -11);
    private static final List<BlockPos> OUTPUT_PIPES = List.of(new BlockPos(1, 1, -12));
    private static final BlockPos END_TANK = new BlockPos(1, 1, -13);
    private static final BlockPos OUTPUT_PUMP_COG = new BlockPos(2, 1, -11);
    private static final BlockPos OUTPUT_PUMP_MOTOR = new BlockPos(2, 1, -12);
    /** A floor lever on top of the output. */
    private static final BlockPos LEVER = new BlockPos(1, 2, -10);
    private static final Direction OUTPUT_FACE = Direction.EAST;

    private static final int PATTERN_SLOT = 0;
    private static final int PULSE_MB = 1000;
    /** Ticks after a pulse within which its order must exist: the pulse queue runs on the controller's next tick. */
    private static final int PULSE_ORDER_TICKS = 2;
    private static final int REFILL_MB = RUN_MB;
    private static final int CYCLES = 3;

    private static final int HOTBAR_SUGAR = 0;
    private static final int HOTBAR_COCOA = 1;
    private static final int HOTBAR_MILK = 2;
    private static final int HOTBAR_CHOCOLATE = 3;
    private static final int HOTBAR_CAKE = 4;
    private static final int HOTBAR_OUTPUT = 5;
    private static final int HOTBAR_EMPTY = 8;

    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int BOARD_TIMEOUT_TICKS = 60;
    private static final int OUTCOME_TIMEOUT_TICKS = 400;
    private static final int MOMENT_TIMEOUT_TICKS = 6000;
    private static final int ORDER_TIMEOUT_TICKS = 12000;
    private static final int LANGUAGE_TIMEOUT_TICKS = 1200;
    private static final int SETTLE_TICKS = 6;
    private static final int HOVER_TICKS = 4;
    private static final int CLICK_GAP_TICKS = 3;
    private static final int MAX_SCROLL_STEPS = 40;
    private static final int PROGRESS_LOG_TICKS = 400;
    private static final int MIXER_DOWN_TICKS = 15;
    private static final long RUN_TIMEOUT_MILLIS = 25L * 60L * 1000L;

    /** The board's cell for "From stock, else make it": row 1, the column the option reads as its value. */
    private static final int BOARD_ROW = 1;
    private static final int BOARD_COLUMN = 1;

    /** Eye offset for a click on the output's back face: in front of it, a little above, clear of the ground. */
    private static final Vec3 OUTPUT_CLICK_EYE = new Vec3(1.6, 0.5, 0.0);
    private static final Vec3 LEVER_CLICK_EYE = new Vec3(0.8, 1.4, 0.6);
    /** From the aisle, looking east at the pillar's top: the output is placed facing the aisle. */
    private static final Vec3 PILLAR_CLICK_EYE = new Vec3(-1.0, 2.2, 0.0);

    private static final CameraView HALL = CameraView.of("hall", 7.5, 6.5, 3.5, 0.5, 0.5, -6.0);
    private static final CameraView AT_MAKER = CameraView.of("maker", -0.8, 3.6, -4.5, 1.2, 2.5, -4.5);
    private static final CameraView MIXER_VIEW = CameraView.of("mixer", 7.0, 4.0, -1.5, 2.0, 1.5, -4.0);
    private static final CameraView COLLECT_VIEW = CameraView.of("collect", 0.5, 3.2, 1.8, 0.5, 0.8, -3.0);
    /** From the aisle beyond the last rail, looking back at the output, its pump and the end tank. */
    private static final CameraView AT_OUTPUT = CameraView.of("output", -1.4, 3.0, -14.6, 1.2, 1.2, -11.0);
    /** At a corner of the output's back face, away from both value boxes (an active box hides Create's overlay). */
    private static final CameraView OUTPUT_GOGGLES = CameraView.of("goggles-output", 3.6, 2.0, -9.0, 2.0, 1.15,
            -9.85);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, MIXING, COLLECT
    }

    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    /** Whether a new production order may start now; false while the option is off and while the milk is missing. */
    private volatile boolean ordersAllowed;
    private volatile Moment armed = Moment.NONE;
    private volatile Moment reached = Moment.NONE;
    @Nullable
    private CranePhase trackedPhase;
    private long phaseSince;
    private int progressPolls;

    // The ledger (server thread).
    private Map<ItemKey, Long> baseItems = Map.of();
    private long baseSugar;
    private long baseCocoa;
    private volatile long baseMilk;
    private long baseChocolate;
    private volatile long recipes;
    private final Map<UUID, Integer> collecting = new HashMap<>();
    private volatile long landed;
    private final Map<UUID, Long> producedSeen = new HashMap<>();
    /** Every order seen, by id, with the game time it was first seen. */
    private final Map<UUID, Long> ordersSeen = new HashMap<>();
    private final Set<UUID> completed = new HashSet<>();
    /** Every {@code TANK_DELIVER} job for the output's demand. */
    private final Set<UUID> deliveries = new HashSet<>();
    /** The output's pending millibuckets as of the last tick; a rise is a pulse. */
    private int lastPending;
    private volatile long pulsedMb;
    private volatile int pulses;
    private volatile long lastPulseTick = Long.MIN_VALUE;
    @Nullable
    private volatile UUID lastOrder;
    private volatile long lastOrderTick = Long.MIN_VALUE;

    @Nullable
    private volatile UUID demand;
    @Nullable
    private volatile UUID firstOrder;
    @Nullable
    private volatile UUID savedCollect;
    private volatile int savedCollectMb;
    private volatile long producedAtSave;
    private volatile long makingAtFreeze;
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;
    private volatile long refillTick;

    private final Map<String, String> english = new HashMap<>();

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fluidmake run"))
                .server(TAG + "clear the area and place the motors", (server, context) -> {
                    BlockPos dock = ChocolateHallLayout.clearAndPlaceMotors(server, context);
                    origin = dock;
                    censusBox = ChocolateHallLayout.censusBox(dock);
                    ChocolateHallLayout.motorAt(server.overworld(), dock.offset(OUTPUT_PUMP_MOTOR), Direction.SOUTH);
                })
                .server(TAG + "build the aisle, the chocolate machine and the press", ChocolateHallLayout::build)
                .serverUntil(TAG + "wait until the warehouse knows every member and its stock",
                        ChocolateHallLayout::ready, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit the crane's tank and set the output's pillar", FluidMakeVisualScenario::configure)
                .server(TAG + "the player flies, wears goggles and holds the pattern items, a blaze cake and the "
                        + "Fluid Output", FluidMakeVisualScenario::equipPlayer);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CAKE, "the creative blaze cake",
                stack -> stack.is(AllItems.CREATIVE_BLAZE_CAKE.get()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the Blaze Burner with the creative blaze cake", BURNER,
                Direction.WEST, new Vec3(-0.55, 1.8, 0.0)));
        script.serverUntil(TAG + "wait until the burner is creative and kindled",
                        (server, context) -> heat(server.overworld(), context.origin()) == HeatLevel.KINDLED,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK one real click with the cake made the burner creative", (server, context) -> {
                    if (!burner(server.overworld(), context.origin()).isCreative())
                        throw new VisualTestException("the burner is kindled but not creative");
                    clearHotbar(server, context, HOTBAR_CAKE);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one real click with a creative blaze cake made the burner "
                            + "under the Basin creative");
                });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_OUTPUT, "the Fluid Output",
                stack -> stack.is(WareworksBlocks.FLUID_OUTPUT.asItem()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the top of the output's pillar", OUTPUT_PILLAR,
                Direction.UP, PILLAR_CLICK_EYE));
        script.serverUntil(TAG + "wait until the output stands facing the aisle and the warehouse knows it",
                        (server, context) -> outputPlaced(server.overworld(), context.origin()), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the output was placed by the click; place its lever, pump and end tank",
                        (server, context) -> {
                            clearHotbar(server, context, HOTBAR_OUTPUT);
                            placeOutputMachine(server, context);
                            LOGGER.info(PREFIX + TAG + "CHECK PASS a real click placed the Fluid Output at {} facing "
                                    + "the aisle, a member of the warehouse; its option reads 'From stock only'",
                                    OUTPUT);
                        });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(HALL).shot("fluidmake-hall");
        if (pass != VisualPass.FLYWHEEL)
            return;
        patternChapter(script);
        filterChapter(script);
        offChapter(script);
        boardChapter(script);
        makingChapter(script);
        rejoinChapter(script);
        deliveredChapter(script);
        pulseChapter(script);
        refusalChapter(script);
        script.server(TAG + "stop the per-tick ledger and prove it", this::finishLedger)
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English "
                        + "and German (a Fluid Output placed and set with real clicks; with 'From stock only' a pulse "
                        + "waited and nothing was made; the board's 'From stock, else make it' made the waiting pulse's "
                        + "{} mB of chocolate through the fluid result pattern, kept across a save and rejoin and "
                        + "delivered once; a second pulse started its order through the pulse queue; without milk the "
                        + "output said why it cannot be made and ordered nothing, and the milk put back started the order "
                        + "without a pulse; {} cycles, item and fluid ledger exact on every tick)", RUN_MB, CYCLES));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT, "recipes=%d landed=%d pulsed=%d moment=%s",
                recipes, landed, pulsedMb, reached));
        ClientLevel level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null) {
            if (level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
                status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                        .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                                + crane.tank().millibuckets() : "none");
            if (level.getBlockEntity(dock.offset(OUTPUT_REL)) instanceof FluidOutputBlockEntity output)
                status.append(" output=").append(output.makesFluid() ? "make" : "stock").append('/')
                        .append(output.pendingMb()).append("mB making=").append(output.fluidSummary().makingMb());
        }
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- the chocolate pattern, written in the station's screen ------------------------------------------------------

    private void patternChapter(VisualScript script) {
        script.camera(AT_MAKER)
                .server(TAG + "open the chocolate station's screen", (server, context) -> {
                    if (!maker(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the chocolate station's screen could not be opened");
                })
                .until(TAG + "wait for the station screen",
                        context -> context.minecraft().screen instanceof WarehouseProductionScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
        FeederVisualScenario.patternEntry(script, PATTERN_SLOT, HOTBAR_SUGAR, Items.SUGAR, 0);
        scrollCell(script, 0, PER_RUN_ITEMS);
        FeederVisualScenario.patternEntry(script, PATTERN_SLOT, HOTBAR_COCOA, Items.COCOA_BEANS, 1);
        scrollCell(script, 1, PER_RUN_ITEMS);
        bucketOnCell(script, HOTBAR_MILK, "the milk bucket", () -> Items.MILK_BUCKET, "fluid cell 0",
                screen -> ScreenInput.productionFluidCell(screen, 0),
                state -> state.fluid(PATTERN_SLOT, 0).filter(cell -> cell.equals(new FluidCell(milkId(), RUN_MB)))
                        .isPresent());
        bucketOnCell(script, HOTBAR_CHOCOLATE, "the chocolate bucket", ChocolateHallLayout::chocolateBucket, "the result cell",
                ScreenInput::productionResultCell,
                state -> state.fluidResult(PATTERN_SLOT).filter(cell -> cell.equals(new FluidCell(CHOCOLATE_ID,
                        RUN_MB))).isPresent());
        script.client(TAG + "park the mouse", FluidMakeVisualScenario::parkProductionMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidmake-pattern")
                .client(TAG + "close the station screen", FluidMakeVisualScenario::closeScreen)
                .until(TAG + "wait until the station screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .server(TAG + "CHECK what the warehouse makes of the pattern", (server, context) -> {
                    ServerLevel level = server.overworld();
                    List<ProductionPattern<ItemKey>> active = maker(level, context.origin()).activePatterns();
                    if (active.size() != 1 || !active.getFirst().fluidResult().equals(Optional.of(
                            new FluidCell(CHOCOLATE_ID, RUN_MB))) || !active.getFirst().fluids().equals(List.of(
                                    new FluidCell(milkId(), RUN_MB))))
                        throw new VisualTestException("the chocolate station plans with " + active);
                    if (!controller(level, context.origin()).producibleFluids().contains(chocolate()))
                        throw new VisualTestException("the aisle does not offer to make chocolate");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS real clicks wrote the pattern {} sugar, {} cocoa beans, {} "
                            + "mB of milk -> {} mB of chocolate", PER_RUN_ITEMS, PER_RUN_ITEMS, RUN_MB, RUN_MB);
                });
    }

    /** Mouse-wheel notches over pattern cell {@code cell} until it reads {@code count}, one per answer of the server. */
    private static void scrollCell(VisualScript script, int cell, int count) {
        int[] scrolledAt = {-1};
        script.until(TAG + "scroll cell " + cell + " to " + count, context -> {
            WarehouseProductionScreen screen = productionScreen(context);
            int shown = screen.state().entry(PATTERN_SLOT, cell).map(ProductionScreenState.EntryView::count).orElse(0);
            if (shown == count)
                return true;
            if (shown != scrolledAt[0]) {
                scrolledAt[0] = shown;
                ScreenInput.scroll(context.minecraft(), ScreenInput.productionCell(screen, cell),
                        shown < count ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_STEPS * 20);
    }

    /** Picks a bucket up, clicks it onto a pattern cell (a ghost, nothing is taken) and puts it back. */
    private static void bucketOnCell(VisualScript script, int hotbar, String what, java.util.function.Supplier<Item> item, String cellName,
            java.util.function.Function<WarehouseProductionScreen, ScreenInput.Point> cell,
            java.util.function.Predicate<ProductionScreenState> written) {
        script.client(TAG + "pick up " + what, context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), hotbar)))
                .until(TAG + what + " hangs on the mouse",
                        context -> productionScreen(context).getMenu().getCarried().is(item.get()), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click " + cellName + " with " + what, context -> ScreenInput.click(context.minecraft(),
                        cell.apply(productionScreen(context))))
                .until(TAG + "the server wrote " + what + " into " + cellName,
                        context -> written.test(productionScreen(context).state()), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put " + what + " back", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), hotbar)))
                .until(TAG + what + " is back in its slot",
                        context -> productionScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    // --- the output's filter, by a real click through Create's release path ------------------------------------------

    private void filterChapter(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CHOCOLATE, "the chocolate bucket",
                stack -> stack.is(chocolateBucket()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        // A first camera move onto the box before the click's own: in the first run the move after the station screen
        // closed left the eye about a block above the view (the crosshair on the lever's top), a second move landed.
        ArmVisualScenario.Click preAim = boxClick("the output's filter slot (first aim)", FluidAmountValueBox.filter());
        script.camera(preAim.label(), context -> ArmVisualScenario.clickView(context, preAim))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "log where the first aim landed", context -> LOGGER.info(PREFIX + TAG + "first aim at "
                        + "the filter slot: eye {}, crosshair {}", context.minecraft().player.getEyePosition(),
                        ArmVisualScenario.describeHit(context)));
        RealClicks.rightClick(script, NAME, boxClick("the output's filter slot with a chocolate bucket",
                FluidAmountValueBox.filter()));
        script.serverUntil(TAG + "wait until the server reads the chocolate filter",
                        (server, context) -> output(server.overworld(), context.origin()).filterFluid()
                                .equals(Optional.of(chocolate())), SYNC_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the output's demand is live",
                        (server, context) -> controller(server.overworld(), context.origin()).isLiveFluidDemand(
                                output(server.overworld(), context.origin()).demandId()), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the filter click set chocolate, the option is off, nothing is ordered",
                        (server, context) -> {
                            FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                            if (output.makesFluid() || output.pendingMb() != 0 || output.amountMb() != PULSE_MB
                                    || output.stockFitted())
                                throw new VisualTestException("after the filter click the output makes "
                                        + output.makesFluid() + ", pending " + output.pendingMb() + ", amount "
                                        + output.amountMb() + ", stock " + output.stockFitted());
                            demand = output.demandId();
                            LOGGER.info(PREFIX + TAG + "CHECK PASS a real click with a chocolate bucket set the "
                                    + "output's filter (read back on the server); 'From stock only', {} mB per pulse, "
                                    + "demand {}", output.amountMb(), demand);
                        })
                .server(TAG + "put the pattern items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- the option off: a pulse waits and nothing is made ------------------------------------------------------------

    private void offChapter(VisualScript script) {
        pulse(script, "with 'From stock only'");
        script.serverUntil(TAG + "wait until the output waits for stock",
                        (server, context) -> {
                            check();
                            return controller(server.overworld(), context.origin()).outputWaitReasonAt(
                                    context.origin().offset(OUTPUT_REL)).isPresent();
                        }, OUTCOME_TIMEOUT_TICKS);
        waitRuleIntervals(script, 3);
        script.server(TAG + "CHECK the waiting pulse made nothing", (server, context) -> {
            check();
            ServerLevel level = server.overworld();
            WarehouseControllerBlockEntity controller = controller(level, context.origin());
            FluidOutputBlockEntity output = output(level, context.origin());
            Optional<NoJobReason> reason = controller.outputWaitReasonAt(output.getBlockPos());
            if (!controller.productionOrders().isEmpty() || output.pendingMb() != PULSE_MB
                    || !reason.equals(Optional.of(NoJobReason.NOT_IN_STOCK))
                    || controller.fluidMakeRefusalFor(output.demandId()).isPresent()
                    || controller.fluidMakePlanCountForTest() != 0)
                throw new VisualTestException("with the option off: orders " + controller.productionOrders()
                        + ", pending " + output.pendingMb() + ", waits for " + reason + ", refusal "
                        + controller.fluidMakeRefusalFor(output.demandId()) + ", planner runs "
                        + controller.fluidMakePlanCountForTest());
            LOGGER.info(PREFIX + TAG + "CHECK PASS with 'From stock only' the pulse waits ({} mB pending, {}) and no "
                    + "order and no planner run came in {} ticks", output.pendingMb(), reason.get(),
                    3 * WareworksConfig.stockRuleIntervalTicks());
        });
        outputGoggles(script, "fluidmake-off", "en_us", "off",
                context -> clientOutput(context).fluidSummary().waiting().isPresent(), context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(OUTPUT_REL));
                    String waiting = waitingLine(NoJobReason.NOT_IN_STOCK);
                    GoggleShots.requireLine(lines, waiting);
                    GoggleShots.requireNoLine(lines, optionLine());
                    GoggleShots.requireNoLine(lines, makingLine(PULSE_MB));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the output's goggles say it waits and nothing is made: {}",
                            lines);
                });
    }

    // --- the board: "From stock, else make it" -------------------------------------------------------------------------

    private void boardChapter(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        ArmVisualScenario.Click click = boxClick("the output's filter box", FluidAmountValueBox.filter());
        RealClicks.fly(script, NAME);
        script.camera(click.label(), context -> ArmVisualScenario.clickView(context, click));
        ArmVisualScenario.untilOrFail(script, TAG + "the crosshair is on the filter box",
                context -> ArmVisualScenario.aimedAt(context, click) && onBox(context, FluidAmountValueBox.filter()),
                RealClicks.AIM_TIMEOUT_TICKS, context -> "the crosshair hits " + ArmVisualScenario.describeHit(context));
        script.serverUntil(TAG + "the server has the player's answer to every teleport",
                        (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)),
                        SYNC_TIMEOUT_TICKS)
                .client(TAG + "press and hold the use button on the filter box", context -> {
                    InputConstants.Key use = context.minecraft().options.keyUse.getKey();
                    KeyMapping.set(use, true);
                    KeyMapping.click(use);
                });
        ArmVisualScenario.untilOrFail(script, TAG + "holding use opens Create's value board",
                context -> context.minecraft().screen instanceof ValueSettingsScreen, BOARD_TIMEOUT_TICKS,
                context -> "the screen is " + context.minecraft().screen + ", use down "
                        + context.minecraft().options.keyUse.isDown());
        script.client(TAG + "let go of the use key mapping (the open board released it already)",
                        context -> KeyMapping.set(context.minecraft().options.keyUse.getKey(), false))
                .waitTicks(HOVER_TICKS)
                .client(TAG + "move the cursor to row " + BOARD_ROW + ", column " + BOARD_COLUMN, context ->
                        ScreenInput.hover(context.minecraft(), ScreenInput.valueBoardCell(board(context), BOARD_ROW,
                                BOARD_COLUMN)))
                .waitTicks(HOVER_TICKS)
                .shotWithGui("fluidmake-board")
                .server(TAG + "orders may start from here on", (server, context) -> {
                    check();
                    ordersAllowed = true;
                })
                .client(TAG + "release the use button on row " + BOARD_ROW + ", column " + BOARD_COLUMN,
                        context -> ScreenInput.releaseUse(context.minecraft(),
                                ScreenInput.valueBoardCell(board(context), BOARD_ROW, BOARD_COLUMN)))
                .until(TAG + "the board is closed", context -> context.minecraft().screen == null, SYNC_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the server reads 'From stock, else make it'",
                        (server, context) -> {
                            check();
                            return output(server.overworld(), context.origin()).makesFluid();
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the board set the option and nothing else", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (output.amountMb() != PULSE_MB || !output.filterFluid().equals(Optional.of(chocolate()))
                            || !output.demandId().equals(demand))
                        throw new VisualTestException("after the board the output has amount " + output.amountMb()
                                + ", filter " + output.filterFluid() + ", demand " + output.demandId());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS use held on the filter box opened Create's value board; the "
                            + "release on row {} set 'From stock, else make it' on the server; amount, filter and "
                            + "demand unchanged", BOARD_ROW);
                })
                .until(TAG + "Create shows the filter box's hover tip",
                        context -> CreateClient.VALUE_SETTINGS_HANDLER.hoverTicks > 0
                                && CreateClient.VALUE_SETTINGS_HANDLER.lastHoverTip != null, SYNC_TIMEOUT_TICKS)
                .client(TAG + "CHECK the hover tip names the board", context -> {
                    List<String> tip = CreateClient.VALUE_SETTINGS_HANDLER.lastHoverTip.stream()
                            .map(Component::getString).toList();
                    String expected = WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_MAKE_TIP).getString();
                    if (!tip.contains(expected))
                        throw new VisualTestException("the filter box's hover tip " + tip + " lacks '" + expected
                                + "'");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the filter box's hover tip: {}", tip);
                })
                .shotWithGui("fluidmake-tip");
        GoggleShots.reach(script, NAME, 0.0);
        script.server(TAG + "arm the moment MIXING", (server, context) -> {
                    reached = Moment.NONE;
                    armed = Moment.MIXING;
                })
                .serverUntil(TAG + "wait until the rule pass starts the waiting pulse's order", (server, context) -> {
                    check();
                    return lastOrder != null;
                }, OUTCOME_TIMEOUT_TICKS)
                .server(TAG + "CHECK one order makes the waiting pulse's chocolate without a new pulse",
                        (server, context) -> {
                            check();
                            WarehouseControllerBlockEntity controller = controller(server.overworld(),
                                    context.origin());
                            List<ProductionOrder<ItemKey, RackPosition>> open = backedOpen(controller);
                            if (open.size() != 1 || pulses != 1 || controller.fluidMakingMbFor(demand) != RUN_MB)
                                throw new VisualTestException("after the option was set: orders " + open + ", "
                                        + pulses + " pulses, making " + controller.fluidMakingMbFor(demand) + " mB");
                            firstOrder = open.getFirst().id();
                            LOGGER.info(PREFIX + TAG + "CHECK PASS the option alone made the waiting pulse's {} mB: "
                                    + "one order {} backed by the output's demand {}, {} ticks after the pulse", RUN_MB,
                                    firstOrder, demand, lastOrderTick - lastPulseTick);
                        });
    }

    // --- being made: the mixer, the collect and the goggles ---------------------------------------------------------

    private void makingChapter(VisualScript script) {
        script.serverUntil(TAG + "wait until the mixer works in the Basin and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.MIXING;
                        }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen mixer", FluidMakeVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS)
                .camera(MIXER_VIEW)
                .shot("fluidmake-mixing");
        freezeAt(script, Moment.COLLECT, "the crane carries collected chocolate out of the intake");
        script.camera(COLLECT_VIEW)
                .shot("fluidmake-collect")
                .server(TAG + "CHECK the crane carries chocolate for the output's order", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    StackerCraneBlockEntity crane = crane(level, context.origin());
                    savedCollect = crane.currentJob().orElseThrow().id();
                    savedCollectMb = crane.tank().millibuckets();
                    ProductionOrder<ItemKey, RackPosition> order = order(level, context.origin(), firstOrder);
                    producedAtSave = order.produced();
                    makingAtFreeze = controller(level, context.origin()).fluidMakingMbFor(demand);
                    if (makingAtFreeze != order.resultAmount() - order.produced() || makingAtFreeze <= 0)
                        throw new VisualTestException("the output has " + makingAtFreeze + " mB being made, the order "
                                + order);
                    LOGGER.info(PREFIX + "{}CHECK PASS the crane carries {} mB of chocolate on collect {}; the order "
                            + "counts {} mB, {} mB are being made for the output", TAG, savedCollectMb, savedCollect,
                            producedAtSave, makingAtFreeze);
                })
                // The goggle summary is synced under a game-time throttle the frozen ticks hold back.
                .server(TAG + "sync the output's goggle summary the frozen ticks hold back", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    output.onGoggleObserved();
                    output.sendData();
                });
        makingGoggles(script, "fluidmake-making", "en_us");
        language.switchTo(script, TAG, "de_de");
        makingGoggles(script, "fluidmake-making-de", "de_de");
        language.switchTo(script, TAG, "es_es");
        makingGoggles(script, "fluidmake-making-es", "es_es");
        language.switchTo(script, TAG, "en_us");
    }

    private void makingGoggles(VisualScript script, String label, String code) {
        outputGoggles(script, label, code, "making",
                context -> clientOutput(context).fluidSummary().makingMb() == makingAtFreeze, context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(OUTPUT_REL));
                    String making = translated(code, "making", makingLine(makingAtFreeze));
                    String option = translated(code, "option", optionLine());
                    GoggleShots.requireLine(lines, making);
                    GoggleShots.requireLine(lines, option);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the output's goggles in {} show the option and what is "
                            + "being made: {}", code, lines);
                });
    }

    // --- a save, quit and rejoin while the crane carries ---------------------------------------------------------------

    private void rejoinChapter(VisualScript script) {
        script.server(TAG + "save the world while the crane carries the collected chocolate", (server, context) -> {
            check();
            StackerCraneBlockEntity crane = crane(server.overworld(), context.origin());
            if (!carriesSavedCollect(crane))
                throw new VisualTestException("the crane does not carry its collect at the save: "
                        + crane.tank().millibuckets() + " mB, job " + crane.currentJob());
            rejoinChecked = false;
            levelAtSave = server.overworld();
            trackedPhase = null;
            server.saveEverything(true, true, true);
        });
        VisualWorld.reload(script, worldProfile());
        RealClicks.fly(script, NAME);
        script.serverUntil(TAG + "the scene is loaded and the warehouse ready after the rejoin",
                        (server, context) -> SceneItemCensus.isFullyLoaded(server.overworld(), censusBox)
                                && controller(server.overworld(), context.origin()).status() == ControllerStatus.READY,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "CHECK the collect and the output's order came back", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the crane after the rejoin");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS after the rejoin the output's order is open again");
                });
    }

    // --- delivered once --------------------------------------------------------------------------------------------------

    private void deliveredChapter(VisualScript script) {
        waitDelivered(script, 1);
        script.camera(AT_OUTPUT).shot("fluidmake-delivered");
    }

    /** Waits until {@code cycle} pulses' chocolate is in the end tank, the output owes nothing and the crane rests. */
    private void waitDelivered(VisualScript script, int cycle) {
        long expected = (long) cycle * PULSE_MB;
        script.serverUntil(TAG + "wait until " + expected + " mB of chocolate are in the end tank and all is at rest",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            BlockPos dock = context.origin();
                            if (++progressPolls % PROGRESS_LOG_TICKS == 0)
                                LOGGER.info(PREFIX + TAG + "making: {} recipes, landed {} mB, bay {} mB, end tank {} "
                                        + "mB, orders {}", recipes, landed, bay(level, dock, CHOCOLATE_BAY)
                                        .millibuckets(), chocolateAt(level, dock.offset(END_TANK)),
                                        controller(level, dock).openProductionOrders());
                            return chocolateAt(level, dock.offset(END_TANK)) == expected && atRest(level, dock);
                        }, ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK cycle " + cycle + " was made once and delivered once", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    int inBay = bay(level, dock, CHOCOLATE_BAY).millibuckets();
                    if (ordersSeen.size() != cycle || completed.size() != cycle || pulses != cycle
                            || landed != (long) cycle * RUN_MB || producedTotal() != (long) cycle * RUN_MB
                            || inBay != 0 || recipes * PER_RECIPE_MB != (long) cycle * RUN_MB)
                        throw new VisualTestException("after cycle " + cycle + ": " + ordersSeen.size() + " orders, "
                                + completed.size() + " complete, " + pulses + " pulses, landed " + landed
                                + " mB, credited " + producedTotal() + " mB, " + recipes + " recipes, bay " + inBay
                                + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS cycle {}: {} mB made in {} recipes, credited once, the end "
                            + "tank holds {} mB after {} delivery trip(s) in all; the bay is empty and the crane rests",
                            cycle, RUN_MB, recipes, expected, deliveries.size());
                });
    }

    private boolean atRest(ServerLevel level, BlockPos dock) {
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity crane = crane(level, dock);
        FluidOutputBlockEntity output = output(level, dock);
        return controller.openProductionOrders().isEmpty() && controller.openRequests().isEmpty()
                && crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE
                && crane.tank().isEmpty() && output.pendingMb() == 0 && output.released().isEmpty();
    }

    // --- a second pulse: the pulse queue starts the order --------------------------------------------------------------

    private void pulseChapter(VisualScript script) {
        pulse(script, "with 'From stock, else make it'");
        script.serverUntil(TAG + "wait until the pulse's order is open", (server, context) -> {
                    check();
                    return ordersSeen.size() == 2;
                }, OUTCOME_TIMEOUT_TICKS)
                .server(TAG + "CHECK the pulse queue started exactly one order at once", (server, context) -> {
                    check();
                    List<ProductionOrder<ItemKey, RackPosition>> open = backedOpen(controller(server.overworld(),
                            context.origin()));
                    long after = lastOrderTick - lastPulseTick;
                    if (open.size() != 1 || pulses != 2 || after < 0 || after > PULSE_ORDER_TICKS)
                        throw new VisualTestException("after the second pulse: orders " + open + ", " + pulses
                                + " pulses, the order " + after + " ticks after the pulse");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a lever pulse with the option on started one order of {} "
                            + "mB {} tick(s) after the pulse (rule interval {})", RUN_MB, after,
                            WareworksConfig.stockRuleIntervalTicks());
                });
        waitDelivered(script, 2);
    }

    // --- no milk: refused, then healed without a pulse ---------------------------------------------------------------

    private void refusalChapter(VisualScript script) {
        script.server(TAG + "empty the milk bay (declared: the milk leaves the world)", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    int inBay = bay(level, context.origin(), MILK_BAY).millibuckets();
                    FluidStack drained = bay(level, context.origin(), MILK_BAY).drain(inBay, false);
                    if (drained.getAmount() != inBay || inBay <= 0)
                        throw new VisualTestException("the milk bay gave " + drained.getAmount() + " of " + inBay
                                + " mB");
                    baseMilk -= inBay;
                    ordersAllowed = false;
                    LOGGER.info(PREFIX + TAG + "declared: {} mB of milk taken out of the milk bay", inBay);
                })
                .serverUntil(TAG + "wait until the warehouse counts no milk",
                        (server, context) -> controller(server.overworld(), context.origin()).fluidStockIndex()
                                .count(milk()) == 0L, SYNC_TIMEOUT_TICKS);
        pulse(script, "without milk");
        script.serverUntil(TAG + "wait until the output's fluid is refused for want of milk", (server, context) -> {
            check();
            return refusal(server, context).filter(FluidMakeVisualScenario::waitsForMilk).isPresent();
        }, OUTCOME_TIMEOUT_TICKS);
        waitRuleIntervals(script, 2);
        script.server(TAG + "CHECK nothing was ordered without milk", (server, context) -> {
            check();
            ServerLevel level = server.overworld();
            Optional<FluidMakeRefusal> refusal = refusal(server, context);
            if (ordersSeen.size() != 2 || !controller(level, context.origin()).openProductionOrders().isEmpty()
                    || refusal.filter(FluidMakeVisualScenario::waitsForMilk).isEmpty()
                    || output(level, context.origin()).pendingMb() != PULSE_MB)
                throw new VisualTestException("without milk: " + ordersSeen.size() + " orders, refusal " + refusal
                        + ", pending " + output(level, context.origin()).pendingMb());
            LOGGER.info(PREFIX + TAG + "CHECK PASS without milk the pulse is refused ({}, missing {}) and nothing was "
                    + "ordered for {} ticks", refusal.get().outcome(), refusal.get().about().orElseThrow(),
                    2 * WareworksConfig.stockRuleIntervalTicks());
        });
        refusalGoggles(script, "fluidmake-refused", "en_us");
        language.switchTo(script, TAG, "de_de");
        refusalGoggles(script, "fluidmake-refused-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        script.server(TAG + "put " + REFILL_MB + " mB of milk back (declared: the milk enters the world)",
                        (server, context) -> {
                            check();
                            int filled = bay(server.overworld(), context.origin(), MILK_BAY).fill(
                                    new FluidStack(milkFluid(), REFILL_MB), false);
                            if (filled != REFILL_MB)
                                throw new VisualTestException("the milk bay took " + filled + " of " + REFILL_MB
                                        + " mB");
                            baseMilk += REFILL_MB;
                            ordersAllowed = true;
                            refillTick = server.overworld().getGameTime();
                            LOGGER.info(PREFIX + TAG + "declared: {} mB of milk put into the milk bay", REFILL_MB);
                        })
                .serverUntil(TAG + "wait until the rule pass starts the order without a pulse", (server, context) -> {
                    check();
                    return ordersSeen.size() == 3;
                }, OUTCOME_TIMEOUT_TICKS)
                .server(TAG + "CHECK the milk healed the refusal without a pulse", (server, context) -> {
                    check();
                    List<ProductionOrder<ItemKey, RackPosition>> open = backedOpen(controller(server.overworld(),
                            context.origin()));
                    if (open.size() != 1 || pulses != 3 || lastPulseTick >= refillTick
                            || refusal(server, context).isPresent())
                        throw new VisualTestException("after the milk: orders " + open + ", " + pulses + " pulses (last "
                                + lastPulseTick + ", refill " + refillTick + "), refusal " + refusal(server, context));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS {} ticks after the milk was put back one order started "
                            + "without a pulse and the refusal is gone", lastOrderTick - refillTick);
                });
        waitDelivered(script, CYCLES);
    }

    private void refusalGoggles(VisualScript script, String label, String code) {
        outputGoggles(script, label, code, "refused",
                context -> clientOutput(context).fluidSummary().makeRefused().isPresent(), context -> {
                    FluidStationGoggleSummary summary = clientOutput(context).fluidSummary();
                    if (!summary.makeRefused().equals(Optional.of(RestockOutcome.WAITING_FOR_FLUID))
                            || !summary.makeAbout().equals(Optional.of(ItemKey.of(Items.MILK_BUCKET))))
                        throw new VisualTestException("the client's summary says " + summary);
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(OUTPUT_REL));
                    String refused = translated(code, "refused", WareworksLang.translateDirect(
                            WareworksLang.GOGGLES_FLUID_OUTPUT_MAKE_REFUSED, WareworksLang.translateDirect(
                                    WareworksLang.fluidMakeReasonKey(RestockOutcome.WAITING_FOR_FLUID))).getString());
                    String missing = translated(code, "missing", WareworksLang.translateDirect(
                            WareworksLang.KEEPER_MISSING_INGREDIENT, FluidContainers.missingName(true,
                                    ItemKey.of(Items.MILK_BUCKET))).getString());
                    GoggleShots.requireLine(lines, refused);
                    GoggleShots.requireLine(lines, missing);
                    String bucketName = new ItemStack(Items.MILK_BUCKET).getHoverName().getString();
                    if (lines.stream().anyMatch(line -> line.contains(bucketName)))
                        throw new VisualTestException("the goggles name the bucket '" + bucketName + "': " + lines);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the output's goggles in {} say why it cannot be made: {}",
                            code, lines);
                });
    }

    private static boolean waitsForMilk(FluidMakeRefusal refusal) {
        return refusal.outcome() == RestockOutcome.WAITING_FOR_FLUID
                && refusal.about().equals(Optional.of(ItemKey.of(Items.MILK_BUCKET)));
    }

    private Optional<FluidMakeRefusal> refusal(MinecraftServer server, VisualContext context) {
        return controller(server.overworld(), context.origin()).fluidMakeRefusalFor(output(server.overworld(),
                context.origin()).demandId());
    }

    // --- shared steps -------------------------------------------------------------------------------------------------

    /** A goggle shot of the output's back face; {@code key} names the shot's English lines for the translations. */
    private void outputGoggles(VisualScript script, String label, String code, String key,
            java.util.function.Predicate<VisualContext> synced, VisualScript.ClientAction check) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, OUTPUT_GOGGLES, label, pos -> pos.offset(OUTPUT_REL), synced, check);
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** {@code line} in English is remembered under {@code key}; in another language it must differ from it. */
    private String translated(String code, String key, String line) {
        if (code.equals("en_us")) {
            english.put(key, line);
        } else {
            String englishLine = english.getOrDefault(key, "");
            if (englishLine.isEmpty() || englishLine.equals(line))
                throw new VisualTestException("'" + line + "' in " + code + " is no translation of '" + englishLine
                        + "'");
        }
        return line;
    }

    /** A lever pulse with real clicks (on, then off); the output's pending demand rises by the amount. */
    private void pulse(VisualScript script, String what) {
        int[] before = {-1};
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.server(TAG + "note the output's pending demand before the pulse " + what,
                (server, context) -> before[0] = output(server.overworld(), context.origin()).pendingMb());
        RealClicks.rightClick(script, NAME, RealClicks.click("the lever on the output (on)", LEVER, Direction.UP,
                LEVER_CLICK_EYE));
        script.serverUntil(TAG + "wait until the lever powers the output", (server, context) -> {
                    check();
                    return leverPowered(server.overworld(), context.origin());
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the pulse " + what + " asked for " + PULSE_MB + " mB", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (output.pendingMb() != before[0] + PULSE_MB)
                        throw new VisualTestException("the pulse left " + output.pendingMb() + " mB pending after "
                                + before[0]);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real lever click {} asked for {} mB (pending {} mB)", what,
                            PULSE_MB, output.pendingMb());
                });
        RealClicks.rightClick(script, NAME, RealClicks.click("the lever on the output (off)", LEVER, Direction.UP,
                LEVER_CLICK_EYE));
        script.serverUntil(TAG + "wait until the lever is off again", (server, context) -> {
            check();
            return !leverPowered(server.overworld(), context.origin());
        }, SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** {@code intervals} whole rule intervals of server ticks, the interval read from the server config at run time. */
    private void waitRuleIntervals(VisualScript script, int intervals) {
        long[] until = {0L};
        script.server(TAG + "start " + intervals + " rule intervals", (server, context) -> until[0] = server
                        .overworld().getGameTime() + (long) intervals * WareworksConfig.stockRuleIntervalTicks()
                        + SETTLE_TICKS)
                .serverUntil(TAG + intervals + " rule intervals have passed", (server, context) -> {
                    check();
                    return server.overworld().getGameTime() >= until[0];
                }, OUTCOME_TIMEOUT_TICKS);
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
                .until(TAG + "the client sees the frozen moment " + moment, FluidMakeVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS);
    }

    private static boolean clientFrozen(VisualContext context) {
        return context.minecraft().level != null && context.minecraft().level.tickRateManager().isFrozen();
    }

    // --- the per-tick watch: ledger, orders and frozen moments --------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        for (int slot : new int[] {HOTBAR_SUGAR, HOTBAR_COCOA, HOTBAR_MILK, HOTBAR_CHOCOLATE})
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.getInventory().selected = HOTBAR_EMPTY;
        player.inventoryMenu.broadcastChanges();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        baseItems = items(level, dock);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, baseItems);
        baseSugar = baseItems.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        baseCocoa = baseItems.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        baseMilk = fluid.getOrDefault(milk(), 0L);
        baseChocolate = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        if (baseMilk != MILK_MB || baseChocolate != 0L)
            throw new VisualTestException("the baseline is not the built scene: " + SceneItemCensus.describe(baseItems)
                    + " / " + SceneFluidCensus.describe(fluid));
        lastPending = output(level, dock).pendingMb();
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {}", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid));
        ordersAllowed = false;
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Every server tick: the rejoin check, the orders, the pulses, the jobs, the collects the crane lands, the item and
     * fluid ledger, the orders against the landings, then the armed moment.
     */
    private void tick(MinecraftServer server) {
        if (!ledgerOn)
            return;
        ServerLevel level = server.overworld();
        BlockPos dock = origin;
        if (dock == null || !SceneItemCensus.isFullyLoaded(level, censusBox))
            return;
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        FluidOutputBlockEntity output = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(level,
                dock.offset(OUTPUT_REL));
        if (crane == null || controller == null || output == null)
            throw new VisualTestException("the dock, the controller or the output is gone");
        long now = level.getGameTime();
        if (!output.demandId().equals(demand))
            throw new VisualTestException("the output's demand id changed from " + demand + " to "
                    + output.demandId());
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders();
        ServerLevel saved = levelAtSave;
        if (saved != null && saved != level) {
            levelAtSave = null;
            UUID id = firstOrder;
            Optional<ProductionOrder<ItemKey, RackPosition>> found = orders.stream()
                    .filter(candidate -> candidate.id().equals(id)).findFirst();
            if (!carriesSavedCollect(crane) || found.isEmpty() || !found.get().isOpen()
                    || found.get().produced() != producedAtSave
                    || !found.get().backingRequest().equals(Optional.of(demand))
                    || backedOpen(controller).size() != 1 || controller.fluidMakingMbFor(demand) != makingAtFreeze
                    || output.pendingMb() != PULSE_MB)
                throw new VisualTestException("on the first tick after the rejoin the crane holds "
                        + crane.tank().millibuckets() + " mB of " + crane.tank().fluid() + " on " + crane.currentJob()
                        + " (saved: collect " + savedCollect + " with " + savedCollectMb + " mB), the order is "
                        + found + ", making " + controller.fluidMakingMbFor(demand) + " mB, pending "
                        + output.pendingMb());
            rejoinChecked = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS on the first tick after the rejoin (game time {}) the crane carries "
                    + "the same {} mB of chocolate on collect {}; the same order, backed by the same demand {}, counts "
                    + "{} mB and {} mB are being made", now, savedCollectMb, savedCollect, demand, producedAtSave,
                    makingAtFreeze);
        }

        // Pulses: the pending demand rises only by a pulse.
        int pending = output.pendingMb();
        if (pending > lastPending) {
            if (pending - lastPending != PULSE_MB)
                throw new VisualTestException("the output's pending demand rose from " + lastPending + " to " + pending);
            pulsedMb += PULSE_MB;
            pulses++;
            lastPulseTick = now;
            LOGGER.info(PREFIX + TAG + "pulse {} at game time {}: {} mB pending", pulses, now, pending);
        }
        lastPending = pending;

        // Orders: each a root of one run of chocolate backed by the output, started only while allowed.
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            if (!ordersSeen.containsKey(order.id())) {
                if (!ordersAllowed)
                    throw new VisualTestException("order " + order + " started while no order may start");
                if (order.isStep() || order.isRestock() || !order.made().equals(Made.fluid(CHOCOLATE_ID))
                        || order.resultAmount() != RUN_MB || !order.backingRequest().equals(Optional.of(demand)))
                    throw new VisualTestException("an order that is not one run of chocolate for the output: " + order);
                ordersSeen.put(order.id(), now);
                lastOrder = order.id();
                lastOrderTick = now;
                LOGGER.info(PREFIX + TAG + "order {} started at game time {}: {} mB of chocolate backed by {}",
                        order.id(), now, order.resultAmount(), demand);
            }
            if (order.state() == ProductionOrderState.COMPLETE)
                completed.add(order.id());
        }
        if (backedOpen(controller).size() > 1)
            throw new VisualTestException("more than one open order is backed by the output: " + orders);

        // Jobs: no FILL; deliveries for the output counted; a collect of chocolate lands once it is no longer the job.
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        if (job.filter(running -> running.type() == JobType.FILL).isPresent())
            throw new VisualTestException("a FILL job runs: " + job.get());
        job.filter(running -> running.type() == JobType.TANK_DELIVER
                && running.requestId().equals(Optional.of(demand))).ifPresent(running -> {
                    if (deliveries.add(running.id()))
                        LOGGER.info(PREFIX + TAG + "delivery trip {} for the output at game time {}", running.id(),
                                now);
                });
        UUID current = job.filter(running -> running.type() == JobType.TANK_COLLECT).map(TransportJob::id)
                .orElse(null);
        if (current != null && crane.tank().fluid().equals(Optional.of(chocolate())))
            collecting.merge(current, crane.tank().millibuckets(), Math::max);
        long inFlight = 0L;
        for (var entry : List.copyOf(collecting.entrySet())) {
            if (entry.getKey().equals(current)) {
                CranePhase phase = crane.craneState().phase();
                if (phase == CranePhase.DROP || phase == CranePhase.RETRACT_TARGET || phase == CranePhase.COMPLETE)
                    inFlight = entry.getValue();
                continue;
            }
            landed += entry.getValue();
            collecting.remove(entry.getKey());
        }

        // The ledger.
        Map<ItemKey, Long> items = items(level, dock);
        long usedSugar = baseSugar - items.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        long usedCocoa = baseCocoa - items.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        if (usedSugar != usedCocoa || usedSugar < recipes)
            throw new VisualTestException("the scene used " + usedSugar + " sugar and " + usedCocoa
                    + " cocoa beans (after " + recipes + " recipes)");
        recipes = usedSugar;
        Map<ItemKey, Long> expected = SceneItemCensus.plus(baseItems, ItemKey.of(Items.SUGAR), -usedSugar);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.COCOA_BEANS), -usedSugar);
        if (!items.equals(expected))
            throw new VisualTestException("items changed beyond the recipes: " + SceneItemCensus.describe(items)
                    + ", the ledger says " + SceneItemCensus.describe(expected));
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        for (FluidKey key : fluid.keySet())
            if (!key.equals(milk()) && !key.equals(chocolate()))
                throw new VisualTestException("a fluid neither milk nor chocolate is in the scene: "
                        + SceneFluidCensus.describe(fluid));
        long milkNow = fluid.getOrDefault(milk(), 0L);
        long chocolateNow = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        long made = PER_RECIPE_MB * recipes;
        if (milkNow + made != baseMilk)
            throw new VisualTestException("milk does not add up: the scene holds " + milkNow + " mB of " + baseMilk
                    + " after " + recipes + " recipes used " + made + " mB");
        if (chocolateNow != baseChocolate + made)
            throw new VisualTestException("chocolate does not add up: the scene holds " + chocolateNow + " mB after "
                    + recipes + " recipes made " + made + " mB");
        // R9: never more made than was pulsed plus one whole run per order started.
        if (made > pulsedMb + (long) RUN_MB * ordersSeen.size())
            throw new VisualTestException(made + " mB of chocolate made for " + pulsedMb + " mB pulsed and "
                    + ordersSeen.size() + " orders");

        // Orders: never above their amount, never falling, never above what the crane landed.
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            if (order.produced() > order.resultAmount())
                throw new VisualTestException("the order " + order.id() + " counts " + order.produced() + " mB of "
                        + order.resultAmount());
            Long before = producedSeen.get(order.id());
            if (before != null && order.produced() < before)
                throw new VisualTestException("the order " + order.id() + " fell from " + before + " to "
                        + order.produced() + " mB");
            producedSeen.put(order.id(), order.produced());
        }
        if (producedTotal() > landed + inFlight)
            throw new VisualTestException("the orders count " + producedTotal() + " mB, the crane landed " + landed
                    + " mB from the intake (" + inFlight + " mB landing now)");

        // The armed moment.
        CranePhase phase = crane.craneState().phase();
        if (phase != trackedPhase) {
            trackedPhase = phase;
            phaseSince = now;
        }
        Moment moment = armed;
        if (moment != Moment.NONE && reachedMoment(moment, level, dock, crane, phase, now - phaseSince)) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): phase {}, crane tank {} mB, {} recipes, landed {} "
                    + "mB", moment, now, phase, crane.tank().millibuckets(), recipes, landed);
        }
    }

    private static boolean reachedMoment(Moment moment, ServerLevel level, BlockPos dock,
            StackerCraneBlockEntity crane, CranePhase phase, long inPhase) {
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        return switch (moment) {
            case MIXING -> level.getBlockEntity(dock.offset(MIXER)) instanceof MechanicalMixerBlockEntity mixer
                    && mixer.running && mixer.runningTicks >= MIXER_DOWN_TICKS;
            case COLLECT -> job.filter(running -> running.type() == JobType.TANK_COLLECT && running.picked())
                    .isPresent() && crane.tank().fluid().equals(Optional.of(chocolate()))
                    && crane.tank().millibuckets() > 0 && phase == CranePhase.TRAVEL_TO_TARGET && inPhase >= 1;
            case NONE -> false;
        };
    }

    private boolean carriesSavedCollect(StackerCraneBlockEntity crane) {
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.id().equals(savedCollect)).isPresent() && crane.tank().millibuckets() == savedCollectMb
                && crane.tank().fluid().equals(Optional.of(chocolate()));
    }

    private List<ProductionOrder<ItemKey, RackPosition>> backedOpen(WarehouseControllerBlockEntity controller) {
        UUID id = demand;
        return controller.productionOrders().stream().filter(order -> order.isOpen()
                && order.backingRequest().equals(Optional.of(id))).toList();
    }

    private long producedTotal() {
        long total = 0L;
        for (long produced : producedSeen.values())
            total += produced;
        return total;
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
        long end = chocolateAt(level, context.origin().offset(END_TANK));
        if (ordersSeen.size() != CYCLES || !completed.containsAll(ordersSeen.keySet()) || pulses != CYCLES
                || pulsedMb != (long) CYCLES * PULSE_MB || landed != (long) CYCLES * RUN_MB
                || producedTotal() != (long) CYCLES * RUN_MB || end != (long) CYCLES * PULSE_MB
                || PER_RECIPE_MB * recipes != (long) CYCLES * RUN_MB)
            throw new VisualTestException("the run ends with " + ordersSeen.size() + " orders (" + completed.size()
                    + " complete), " + pulses + " pulses of " + pulsedMb + " mB, " + recipes + " recipes, landed "
                    + landed + " mB, credited " + producedTotal() + " mB, end tank " + end + " mB");
        LOGGER.info(PREFIX + TAG + "CHECK PASS over {} server ticks: {} pulses asked {} mB, {} orders made {} mB in {} "
                + "recipes, each credited once on its collect, {} delivery trip(s) brought exactly {} mB into the end "
                + "tank", running.ticks(), pulses, pulsedMb, ordersSeen.size(), PER_RECIPE_MB * recipes, recipes,
                deliveries.size(), end);
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
    }

    private Map<ItemKey, Long> items(ServerLevel level, BlockPos dock) {
        return ChocolateHallLayout.items(level, dock, censusBox);
    }

    // --- texts ---------------------------------------------------------------------------------------------------------

    private static String waitingLine(NoJobReason reason) {
        return WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_STATION_WAITING,
                WareworksLang.translateDirect(WareworksLang.noJobReasonKey(reason))).getString();
    }

    private static String optionLine() {
        return WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKES).getString();
    }

    private static String makingLine(long mb) {
        return WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKING,
                WareworksLang.number(mb).component()).getString();
    }

    // --- clicks and the board ------------------------------------------------------------------------------------------

    /** A click on {@code box} of the output's back face: the point Create's own transform puts the box at. */
    private static ArmVisualScenario.Click boxClick(String label, FluidAmountValueBox box) {
        Vec3 local = box.fromSide(OUTPUT_FACE).getLocalOffset(null, null, null);
        return new ArmVisualScenario.Click(label, OUTPUT_REL, OUTPUT_FACE, local, OUTPUT_CLICK_EYE);
    }

    /** Whether the crosshair hits {@code box} on the output's clicked face, by Create's own hit test. */
    private static boolean onBox(VisualContext context, FluidAmountValueBox box) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(context.minecraft().hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK)
            return false;
        BlockPos pos = context.origin().offset(OUTPUT_REL);
        return hit.getBlockPos().equals(pos) && box.fromSide(hit.getDirection()).testHit(level, pos,
                level.getBlockState(pos), hit.getLocation().subtract(Vec3.atLowerCornerOf(pos)));
    }

    private static ValueSettingsScreen board(VisualContext context) {
        if (context.minecraft().screen instanceof ValueSettingsScreen board)
            return board;
        throw new VisualTestException("the value board is not open (screen: " + context.minecraft().screen + ")");
    }

    private static WarehouseProductionScreen productionScreen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseProductionScreen screen)
            return screen;
        throw new VisualTestException("the production screen is not open (screen: " + context.minecraft().screen + ")");
    }

    /** The cursor in the window's title row: on no tab, cell, slot or line. */
    private static void parkProductionMouse(VisualContext context) {
        WarehouseProductionScreen screen = productionScreen(context);
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 120.0,
                screen.getGuiTop() + 6.0));
    }

    private static void closeScreen(VisualContext context) {
        LocalPlayer player = context.minecraft().player;
        if (player != null)
            player.closeContainer();
    }

    // --- build and state (server thread) ---------------------------------------------------------------------------------

    /** The crane gets a Crane Fluid Tank; the output's pillar is set and its pump motor turned on. */
    private static void configure(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        StackerCraneBlockEntity crane = crane(level, dock);
        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        if (!crane.hasTank())
            throw new VisualTestException("the crane took no tank");
        if (!layout(dock).rackPos(OUTPUT).equals(dock.offset(OUTPUT_REL)))
            throw new VisualTestException("the output's rack is at " + layout(dock).rackPos(OUTPUT) + ", the click "
                    + "aims at " + dock.offset(OUTPUT_REL));
        level.setBlockAndUpdate(dock.offset(OUTPUT_PILLAR), AllBlocks.ANDESITE_CASING.getDefaultState());
        ChocolateHallLayout.motor(level, dock.offset(OUTPUT_PUMP_MOTOR)).generatedSpeed
                .setValue(ChocolateHallLayout.PUMP_RPM);
    }

    /** The lever on the output's top, the pump on its north face into an empty Create Fluid Tank, the cog last. */
    private static void placeOutputMachine(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        level.setBlockAndUpdate(dock.offset(LEVER), net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState()
                .setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.FACING, Direction.EAST)
                .setValue(LeverBlock.POWERED, false));
        level.setBlockAndUpdate(dock.offset(END_TANK), AllBlocks.FLUID_TANK.getDefaultState());
        level.setBlockAndUpdate(dock.offset(OUTPUT_PUMP), ChocolateHallLayout.pump(Direction.NORTH));
        ChocolateHallLayout.placePipes(level, dock, OUTPUT_PUMP, OUTPUT_PIPES, END_TANK);
        level.setBlockAndUpdate(dock.offset(OUTPUT_PUMP_COG), ChocolateHallLayout.cog(Direction.Axis.Z));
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
        player.getInventory().setItem(HOTBAR_SUGAR, new ItemStack(Items.SUGAR));
        player.getInventory().setItem(HOTBAR_COCOA, new ItemStack(Items.COCOA_BEANS));
        player.getInventory().setItem(HOTBAR_MILK, new ItemStack(Items.MILK_BUCKET));
        player.getInventory().setItem(HOTBAR_CHOCOLATE, new ItemStack(chocolateBucket()));
        player.getInventory().setItem(HOTBAR_CAKE, AllItems.CREATIVE_BLAZE_CAKE.asStack());
        player.getInventory().setItem(HOTBAR_OUTPUT, WareworksBlocks.FLUID_OUTPUT.asStack());
        player.getInventory().selected = HOTBAR_EMPTY;
        player.inventoryMenu.broadcastChanges();
    }

    private static void clearHotbar(MinecraftServer server, VisualContext context, int slot) {
        ServerPlayer player = context.serverPlayer(server);
        player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
    }

    private static boolean outputPlaced(ServerLevel level, BlockPos dock) {
        BlockPos pos = dock.offset(OUTPUT_REL);
        if (!(level.getBlockEntity(pos) instanceof FluidOutputBlockEntity output))
            return false;
        Direction facing = level.getBlockState(pos).getValue(FluidOutputBlock.FACING);
        if (facing != ChocolateHallLayout.inward(layout(dock), OUTPUT))
            throw new VisualTestException("the click placed the output facing " + facing + ", not the aisle");
        if (output.makesFluid())
            throw new VisualTestException("a new output starts with 'From stock, else make it'");
        return !controller(level, dock).isMembershipDirty();
    }

    private static boolean leverPowered(ServerLevel level, BlockPos dock) {
        BlockState state = level.getBlockState(dock.offset(LEVER));
        if (!(state.getBlock() instanceof LeverBlock))
            throw new VisualTestException("the lever on the output is gone: " + state);
        return state.getValue(LeverBlock.POWERED);
    }

    /** Millibuckets of chocolate in the tanks of the block at {@code pos}, read without draining. */
    private static long chocolateAt(ServerLevel level, BlockPos pos) {
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        long total = 0;
        if (handler != null)
            for (int tank = 0; tank < handler.getTanks(); tank++) {
                FluidStack stack = handler.getFluidInTank(tank);
                if (!stack.isEmpty() && FluidKey.of(stack).equals(chocolate()))
                    total += stack.getAmount();
            }
        return total;
    }

    private static FluidOutputBlockEntity output(ServerLevel level, BlockPos dock) {
        FluidOutputBlockEntity output = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(level,
                dock.offset(OUTPUT_REL));
        if (output == null)
            throw new VisualTestException("the fluid output is missing");
        return output;
    }

    private static FluidOutputBlockEntity clientOutput(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(OUTPUT_REL))
                instanceof FluidOutputBlockEntity output))
            throw new VisualTestException("the client has no fluid output");
        return output;
    }

    private static ProductionOrder<ItemKey, RackPosition> order(ServerLevel level, BlockPos dock, UUID id) {
        return controller(level, dock).productionOrders().stream().filter(order -> order.id().equals(id)).findFirst()
                .orElseThrow(() -> new VisualTestException("the order " + id + " is gone"));
    }
}
