package dev.wareworks.dev;

import static dev.wareworks.dev.ChocolateHallLayout.AISLE;
import static dev.wareworks.dev.ChocolateHallLayout.BURNER;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_BAY;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_ID;
import static dev.wareworks.dev.ChocolateHallLayout.EMPTIES;
import static dev.wareworks.dev.ChocolateHallLayout.EMPTY_BUCKETS;
import static dev.wareworks.dev.ChocolateHallLayout.INTAKE_C_REL;
import static dev.wareworks.dev.ChocolateHallLayout.MAKER_REL;
import static dev.wareworks.dev.ChocolateHallLayout.MILK_MB;
import static dev.wareworks.dev.ChocolateHallLayout.MIXER;
import static dev.wareworks.dev.ChocolateHallLayout.PER_BAR_MB;
import static dev.wareworks.dev.ChocolateHallLayout.PER_RECIPE_MB;
import static dev.wareworks.dev.ChocolateHallLayout.PER_RUN_ITEMS;
import static dev.wareworks.dev.ChocolateHallLayout.PRESS_STATION;
import static dev.wareworks.dev.ChocolateHallLayout.PRESS_STATION_REL;
import static dev.wareworks.dev.ChocolateHallLayout.RUN_MB;
import static dev.wareworks.dev.ChocolateHallLayout.bar;
import static dev.wareworks.dev.ChocolateHallLayout.bay;
import static dev.wareworks.dev.ChocolateHallLayout.bucket;
import static dev.wareworks.dev.ChocolateHallLayout.burner;
import static dev.wareworks.dev.ChocolateHallLayout.chestOf;
import static dev.wareworks.dev.ChocolateHallLayout.chocolate;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucket;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucketKey;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateFluid;
import static dev.wareworks.dev.ChocolateHallLayout.clientMaker;
import static dev.wareworks.dev.ChocolateHallLayout.controller;
import static dev.wareworks.dev.ChocolateHallLayout.crane;
import static dev.wareworks.dev.ChocolateHallLayout.heat;
import static dev.wareworks.dev.ChocolateHallLayout.intake;
import static dev.wareworks.dev.ChocolateHallLayout.layout;
import static dev.wareworks.dev.ChocolateHallLayout.maker;
import static dev.wareworks.dev.ChocolateHallLayout.milk;
import static dev.wareworks.dev.ChocolateHallLayout.milkId;
import static dev.wareworks.dev.ChocolateHallLayout.overflowChocolate;
import static dev.wareworks.dev.ChocolateHallLayout.station;
import static dev.wareworks.dev.ChocolateHallLayout.terminal;
import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;

import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.TerminalFluids;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.job.RequestKind;
import dev.wareworks.core.job.RetrievalRequest;
import dev.wareworks.core.terminal.ContainerPlan;
import dev.wareworks.core.terminal.FluidQuestion;
import dev.wareworks.core.terminal.FluidRowState;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.Minecraft;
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
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Scenario "fluidresult" (issue #82, ADR-096): a production pattern that <b>makes a fluid</b>. Milk, sugar and cocoa
 * beans become chocolate in a heated Basin under a Mechanical Mixer; the Basin's spout pours the chocolate into an Item
 * Drain, a pump draws the drain into a Fluid Intake, and a crane with a Crane Fluid Tank collects it into the chocolate
 * bay, which completes the fluid order.
 * <p>
 * The layout follows {@link FluidWorldShowcaseScenario}, with the milk brought by the chocolate station's tank route
 * (ADR-093) instead of a Fluid Output: the crane pours the milk into the station's tank, a pump on the station's back
 * face carries it into the Basin, and a funnel under the station's front drops the sugar and the cocoa beans into it.
 * The chocolate press of the showcase stands on the left wall (250 mB of chocolate -> 1 Bar of Chocolate, tank route).
 * <p>
 * Every step a player takes is a real one ({@link RealClicks}, {@link ScreenInput}, {@link TerminalOrder}):
 * <ol>
 *   <li>the chocolate station's pattern written in its screen: sugar and cocoa beans by cursor into two cells and the
 *       wheel to 4 each, a milk bucket into fluid cell 0 (1000 mB), a chocolate bucket on the result cell (a fluid
 *       result of 1000 mB) and the wheel on it;</li>
 *   <li>the terminal shows the chocolate at 0 mB as a fluid that can be made; then 2000 mB of chocolate are put into
 *       the bay (declared) and 5 buckets asked for: the question serves 2 from the bay and makes 3000 mB first, into 3
 *       of the 8 stocked empty buckets (English and German), accepted with a real click;</li>
 *   <li>frozen moments: the mixer at work and the crane carrying collected chocolate out of the intake; the station's
 *       goggles with the order's progress in English and German;</li>
 *   <li>a save, quit and rejoin while the crane carries the collected chocolate: on the first tick of the new server
 *       the same collect with the same millibuckets, the order credited with nothing more;</li>
 *   <li>the five filled buckets reach the terminal;</li>
 *   <li>a chain: the bays hold 0 mB of chocolate, the empty buckets leave the warehouse (declared), and 2 Bars of
 *       Chocolate are ordered at the terminal. The chocolate is made first (1000 mB, one run), the press line goes by
 *       tank, the crane pours 500 mB into the press station, 2 bars are made and 500 mB stay in the bay.</li>
 * </ol>
 * On <b>every server tick</b> ({@link ServerTickWatch}): the milk in the scene plus 250 mB per mixer recipe is the milk
 * of the start; the chocolate in the scene (the Basin's spout buffer, the drain, the intake, the crane's tank, the bays,
 * the buckets and the station tanks) plus 250 mB per bar pressed is the chocolate of the start plus 250 mB per recipe;
 * the items differ from the start only by the recipes, the bars and the buckets filled; every fluid order's
 * {@code Produced} stays within its amount and never above what the crane landed from the intake; a {@code FILL} job
 * starts only once the chocolate bay holds all it fills, so no chocolate is filled before it is in a bay.
 * <p>
 * Grep {@code fluidresult: ALL CHECKS PASSED in English and German}.
 */
public final class FluidResultVisualScenario implements VisualScenario {
    public static final String NAME = "fluidresult";

    private static final String WORLD_FOLDER = "wareworks_visual_fluidresult";
    private static final String TAG = NAME + ": ";

    private static final int BUCKET_MB = 1000;
    private static final int PUT_MB = 2000;
    private static final int ASKED_BUCKETS = 5;
    private static final int MADE_MB = ASKED_BUCKETS * BUCKET_MB - PUT_MB;
    private static final int BARS = 2;
    private static final int PER_BAR_MB = 250;
    private static final int RESULT_STEP_MB = 50;

    private static final int HOTBAR_SUGAR = 0;
    private static final int HOTBAR_COCOA = 1;
    private static final int HOTBAR_MILK = 2;
    private static final int HOTBAR_CHOCOLATE = 3;
    private static final int HOTBAR_CAKE = 4;
    private static final int PATTERN_SLOT = 0;

    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int MOMENT_TIMEOUT_TICKS = 6000;
    private static final int ORDER_TIMEOUT_TICKS = 12000;
    private static final int LANGUAGE_TIMEOUT_TICKS = 1200;
    private static final int SETTLE_TICKS = 6;
    private static final int CLICK_GAP_TICKS = 3;
    private static final int MAX_SCROLL_STEPS = 40;
    private static final int PROGRESS_LOG_TICKS = 400;
    /** Ticks of a mixer's run after which its head is down in the Basin. */
    private static final int MIXER_DOWN_TICKS = 15;
    private static final long RUN_TIMEOUT_MILLIS = 20L * 60L * 1000L;

    private static final CameraView HALL = CameraView.of("hall", 7.5, 6.5, 3.5, 0.5, 0.5, -5.0);
    private static final CameraView AT_MAKER = CameraView.of("maker", -0.8, 3.6, -4.5, 1.2, 2.5, -4.5);
    private static final CameraView AT_TERMINAL = CameraView.of("terminal", 0.5, 2.3, -4.6, -0.5, 0.6, -5.5);
    private static final CameraView MIXER_VIEW = CameraView.of("mixer", 7.0, 4.0, -1.5, 2.0, 1.5, -4.0);
    private static final CameraView COLLECT_VIEW = CameraView.of("collect", 0.5, 3.2, 1.8, 0.5, 0.8, -3.0);
    /** From above the pump's cog, at the station's top face (the pump covers its back face), as in cranetank. */
    private static final CameraView MAKER_GOGGLES = CameraView.of("goggles-maker", 2.6, 4.6, -6.6, 1.5, 3.0, -5.5);
    private static final CameraView POUR_VIEW = CameraView.of("pour", 0.5, 3.4, -11.5, -0.5, 2.4, -7.0);
    private static final CameraView PRESS_VIEW = CameraView.of("press", -4.8, 4.4, -9.8, -1.5, 2.0, -6.3);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, MIXING, COLLECT, CHAIN_POUR
    }

    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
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
    private long baseMilk;
    private long baseChocolate;
    private long baseChocolateBuckets;
    private volatile long recipes;
    private volatile long barsPressed;
    private volatile long filledBuckets;
    /** Chocolate the crane collected from the intake, per collect job, at the most its tank held on that job. */
    private final Map<UUID, Integer> collecting = new HashMap<>();
    /** Chocolate the crane's collects have landed, in mB. */
    private volatile long landed;
    /** The largest {@code Produced} seen of every fluid order, kept after an order leaves the controller's list. */
    private final Map<UUID, Long> producedSeen = new HashMap<>();
    /** The FILL jobs already checked. */
    private final java.util.Set<UUID> fillsSeen = new java.util.HashSet<>();

    // The collect the save happens during (server thread).
    @Nullable
    private volatile UUID savedCollect;
    private volatile int savedCollectMb;
    @Nullable
    private volatile UUID madeOrder;
    private volatile long producedAtSave;
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;

    private volatile List<String> englishQuestion = List.of();
    private volatile List<String> englishGoggleRows = List.of();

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fluidresult run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the aisle, the chocolate machine and the press", ChocolateHallLayout::build)
                .serverUntil(TAG + "wait until the warehouse knows every member and its stock", ChocolateHallLayout::ready,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit the crane's tank and set the press's pattern", FluidResultVisualScenario::configure)
                .server(TAG + "the player flies, wears goggles and holds the pattern items and a blaze cake",
                        FluidResultVisualScenario::equipPlayer);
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
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_CAKE, ItemStack.EMPTY);
                    player.getInventory().selected = 8;
                    player.inventoryMenu.broadcastChanges();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one real click with a creative blaze cake made the burner "
                            + "under the Basin creative");
                });
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(HALL, NAME);
        if (pass != VisualPass.FLYWHEEL)
            return;
        patternChapter(script);
        rowChapter(script);
        offerChapter(script);
        makingChapter(script);
        chainChapter(script);
        script.server(TAG + "stop the ledger and prove the fluid orders", this::finishLedger)
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English "
                        + "and German (a fluid result pattern written with real clicks, the chocolate offered at 0 mB, "
                        + "a make offer serving {} mB now and making {} mB, the made chocolate collected from a Fluid "
                        + "Intake and credited once across a save and rejoin, a chain of {} bars whose chocolate was "
                        + "made first, item and fluid ledger exact on every tick)", PUT_MB, MADE_MB, BARS));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT, "recipes=%d bars=%d filled=%d landed=%d "
                + "moment=%s", recipes, barsPressed, filledBuckets, landed, reached));
        ClientLevel level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
            status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                    .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                            + crane.tank().millibuckets() : "none");
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- chapter 1: the chocolate pattern, written in the station's screen ---------------------------------------------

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
        milkEntry(script);
        resultEntry(script);
        scrollResult(script, RUN_MB - RESULT_STEP_MB);
        scrollResult(script, RUN_MB);
        script.client(TAG + "CHECK the pattern on the client", context -> {
                    ProductionScreenState state = productionScreen(context).state();
                    Optional<FluidCell> milk = state.fluid(PATTERN_SLOT, 0);
                    Optional<FluidCell> made = state.fluidResult(PATTERN_SLOT);
                    if (!entryIs(state, 0, Items.SUGAR) || !entryIs(state, 1, Items.COCOA_BEANS)
                            || milk.isEmpty() || !milk.get().fluid().equals(milkId())
                            || milk.get().millibuckets() != RUN_MB || made.isEmpty()
                            || !made.get().equals(new FluidCell(CHOCOLATE_ID, RUN_MB))
                            || state.result(PATTERN_SLOT).isPresent())
                        throw new VisualTestException("the pattern reads " + state.entry(PATTERN_SLOT, 0) + ", "
                                + state.entry(PATTERN_SLOT, 1) + ", " + milk + " -> " + made + " / item "
                                + state.result(PATTERN_SLOT));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the pattern reads {} sugar, {} cocoa beans, {} -> {}",
                            PER_RUN_ITEMS, PER_RUN_ITEMS, milk.get(), made.get());
                })
                .client(TAG + "park the mouse", FluidResultVisualScenario::parkProductionMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidresult-pattern")
                .client(TAG + "rest the mouse on the result cell", context -> ScreenInput.hover(context.minecraft(),
                        ScreenInput.productionResultCell(productionScreen(context))))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the result cell's tooltip", context -> {
                    WarehouseProductionScreen screen = productionScreen(context);
                    List<String> tooltip = strings(ScreenInput.productionTooltip(screen,
                            ScreenInput.productionResultCell(screen)));
                    String chocolateName = chocolate().hoverName().getString();
                    String switchHint = WareworksLang.translateDirect(WareworksLang.PRODUCTION_RESULT_FLUID_SWITCH)
                            .getString();
                    if (tooltip.stream().noneMatch(line -> line.contains(chocolateName))
                            || !tooltip.contains(switchHint))
                        throw new VisualTestException("the result cell's tooltip is " + tooltip);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the result cell's tooltip: {}", tooltip);
                })
                .shot("fluidresult-pattern-tooltip")
                .client(TAG + "close the station screen", FluidResultVisualScenario::closeScreen)
                .until(TAG + "wait until the station screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .server(TAG + "check what the warehouse makes of the pattern", FluidResultVisualScenario::assertPattern)
                .server(TAG + "put the pattern items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
    }

    private static boolean entryIs(ProductionScreenState state, int cell, Item item) {
        return state.entry(PATTERN_SLOT, cell).filter(entry -> entry.key().equals(ItemKey.of(item))
                && entry.count() == PER_RUN_ITEMS && !entry.filter()).isPresent();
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

    /** Picks the milk bucket up, clicks it into fluid cell 0 and puts it back: the cell is a ghost, nothing is taken. */
    private static void milkEntry(VisualScript script) {
        script.client(TAG + "pick up the milk bucket", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_MILK)))
                .until(TAG + "the milk bucket hangs on the mouse",
                        context -> productionScreen(context).getMenu().getCarried().is(Items.MILK_BUCKET),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click fluid cell 0 with the milk bucket", context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.productionFluidCell(productionScreen(context), 0)))
                .until(TAG + "the server wrote 1000 mB of milk into fluid cell 0",
                        context -> productionScreen(context).state().fluid(PATTERN_SLOT, 0)
                                .filter(cell -> cell.fluid().equals(milkId()) && cell.millibuckets() == RUN_MB)
                                .isPresent(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put the milk bucket back", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_MILK)))
                .until(TAG + "the milk bucket is back in its slot",
                        context -> productionScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    /** Picks the chocolate bucket up and clicks it onto the result cell: a fluid result of 1000 mB of chocolate. */
    private static void resultEntry(VisualScript script) {
        script.client(TAG + "pick up the chocolate bucket", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_CHOCOLATE)))
                .until(TAG + "the chocolate bucket hangs on the mouse",
                        context -> productionScreen(context).getMenu().getCarried().is(chocolateBucket()),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click the result cell with the chocolate bucket", context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.productionResultCell(productionScreen(context))))
                .until(TAG + "the server wrote a fluid result of 1000 mB of chocolate",
                        context -> productionScreen(context).state().fluidResult(PATTERN_SLOT)
                                .filter(cell -> cell.equals(new FluidCell(CHOCOLATE_ID, RUN_MB))).isPresent(),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put the chocolate bucket back", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), HOTBAR_CHOCOLATE)))
                .until(TAG + "the chocolate bucket is back in its slot",
                        context -> productionScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    /** Mouse-wheel notches over the result cell until its fluid result reads {@code target} mB. */
    private static void scrollResult(VisualScript script, int target) {
        int[] scrolledAt = {-1};
        script.until(TAG + "scroll the fluid result to " + target + " mB", context -> {
            WarehouseProductionScreen screen = productionScreen(context);
            int shown = screen.state().fluidResult(PATTERN_SLOT).map(FluidCell::millibuckets).orElse(0);
            if (shown == target)
                return true;
            if (shown != scrolledAt[0]) {
                scrolledAt[0] = shown;
                ScreenInput.scroll(context.minecraft(), ScreenInput.productionResultCell(screen),
                        shown < target ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_STEPS * 20).client(TAG + "CHECK the wheel set the fluid result to " + target + " mB",
                context -> LOGGER.info(PREFIX + TAG + "CHECK PASS the wheel on the result cell reads {} mB", target));
    }

    private static void assertPattern(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        WarehouseProductionBlockEntity station = maker(level, context.origin());
        List<ProductionPattern<ItemKey>> active = station.activePatterns();
        if (active.size() != 1 || !active.getFirst().fluidResult().equals(Optional.of(new FluidCell(CHOCOLATE_ID,
                RUN_MB))) || !active.getFirst().fluids().equals(List.of(new FluidCell(milkId(), RUN_MB))))
            throw new VisualTestException("the chocolate station plans with " + active);
        if (!controller(level, context.origin()).producibleFluids().contains(chocolate()))
            throw new VisualTestException("the aisle does not offer to make chocolate: "
                    + controller(level, context.origin()).producibleFluids());
        LOGGER.info(PREFIX + TAG + "CHECK PASS the station makes {} mB of chocolate per run and the aisle offers it",
                RUN_MB);
    }

    // --- chapter 2: the chocolate row at 0 mB --------------------------------------------------------------------------

    private void rowChapter(VisualScript script) {
        openTerminal(script, "the chocolate as a fluid that can be made",
                screen -> row(screen).filter(found -> found.state() == FluidRowState.MAKEABLE).isPresent());
        script.client(TAG + "CHECK the chocolate row at 0 mB", context -> {
                    TerminalFluids.Row row = row(terminalScreen(context)).orElseThrow();
                    if (row.storedMb() != 0L || !row.makeableFluid())
                        throw new VisualTestException("the chocolate row is " + row);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the terminal shows the chocolate at 0 mB as makeable: {}",
                            row);
                })
                .client(TAG + "rest the mouse on the chocolate cell", context -> ScreenInput.hover(context.minecraft(),
                        chocolateCell(terminalScreen(context))))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the chocolate cell's tooltip", context -> {
                    List<String> tooltip = strings(tooltipAtMouse(context, terminalScreen(context)));
                    String joined = String.join(" ", tooltip);
                    String makeable = WareworksLang.translateDirect(WareworksLang.TERMINAL_FLUID_NO_FLUID_MAKEABLE)
                            .getString();
                    if (!joined.contains(makeable))
                        throw new VisualTestException("the chocolate cell's tooltip is " + tooltip + ", expected '"
                                + makeable + "'");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the chocolate cell's tooltip {}", tooltip);
                })
                .shot("fluidresult-row");
        closeTerminal(script);
        script.server(TAG + "put " + PUT_MB + " mB of chocolate into the chocolate bay (declared)",
                        (server, context) -> {
                            check();
                            FluidBayBlockEntity bay = bay(server.overworld(), context.origin(), CHOCOLATE_BAY);
                            if (bay.fill(new FluidStack(chocolateFluid(), PUT_MB), false) != PUT_MB)
                                throw new VisualTestException("the chocolate bay refused " + PUT_MB + " mB");
                            baseChocolate += PUT_MB;
                            LOGGER.info(PREFIX + TAG + "declared: {} mB of chocolate put into the bay", PUT_MB);
                        })
                .serverUntil(TAG + "wait until the warehouse counts the chocolate",
                        (server, context) -> controller(server.overworld(), context.origin()).fluidStockIndex()
                                .count(chocolate()) == PUT_MB, SYNC_TIMEOUT_TICKS);
    }

    // --- chapter 3: the make offer ---------------------------------------------------------------------------------

    private void offerChapter(VisualScript script) {
        openTerminal(script, "the chocolate in the bay",
                screen -> row(screen).filter(found -> found.storedMb() == PUT_MB).isPresent());
        amount(script, ASKED_BUCKETS);
        script.client(TAG + "click the chocolate cell", context -> ScreenInput.click(context.minecraft(),
                        chocolateCell(terminalScreen(context))))
                .until(TAG + "the fluid question is on screen", context -> terminalScreen(context).fluidQuestion()
                        != null, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "CHECK the question serves " + PUT_MB + " mB now and makes " + MADE_MB + " mB",
                        context -> {
                            WarehouseTerminalScreen screen = terminalScreen(context);
                            FluidQuestion<ItemKey, FluidKey> question = screen.fluidQuestion();
                            List<ContainerPlan.Portion<ItemKey>> stock = List.of(new ContainerPlan.Portion<>(bucket(),
                                    chocolateBucketKey(), BUCKET_MB, PUT_MB / BUCKET_MB));
                            List<ContainerPlan.Portion<ItemKey>> made = List.of(new ContainerPlan.Portion<>(bucket(),
                                    chocolateBucketKey(), BUCKET_MB, MADE_MB / BUCKET_MB));
                            if (question == null || question.askedMb() != (long) ASKED_BUCKETS * BUCKET_MB
                                    || question.servedMb() != (long) ASKED_BUCKETS * BUCKET_MB
                                    || !question.portions().equals(stock) || question.make().isPresent()
                                    || !question.makeFluid().equals(Optional.of(new FluidQuestion.FluidMake<>(MADE_MB,
                                            made, 0))))
                                throw new VisualTestException("the question is " + question);
                            List<String> lines = strings(screen.fluidQuestionLines(question));
                            String makeLine = WareworksLang.translateDirect(WareworksLang.TERMINAL_FLUID_MAKE_FLUID,
                                    WarehouseTerminalScreen.bucketsText(MADE_MB), chocolate().hoverName()).getString();
                            if (!lines.contains(makeLine))
                                throw new VisualTestException("the question reads " + lines + ", expected '" + makeLine
                                        + "'");
                            englishQuestion = lines;
                            LOGGER.info(PREFIX + TAG + "CHECK PASS the question: {} portions {} make {}: {}",
                                    question.servedMb(), question.portions(), question.makeFluid().get(), lines);
                        })
                .server(TAG + "asking requested nothing", FluidResultVisualScenario::checkNothingRequested)
                .client(TAG + "park the mouse", FluidResultVisualScenario::parkTerminalMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidresult-offer");
        language.switchTo(script, TAG, "de_de");
        script.client(TAG + "CHECK the question in German", context -> {
                    WarehouseTerminalScreen screen = terminalScreen(context);
                    FluidQuestion<ItemKey, FluidKey> question = screen.fluidQuestion();
                    if (question == null || question.makeFluid().isEmpty())
                        throw new VisualTestException("the language switch dropped the question: " + question);
                    List<String> lines = strings(screen.fluidQuestionLines(question));
                    if (lines.size() != englishQuestion.size() || lines.equals(englishQuestion))
                        throw new VisualTestException("the German question " + lines + " is no translation of "
                                + englishQuestion);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the German question: {}", lines);
                })
                .client(TAG + "park the mouse", FluidResultVisualScenario::parkTerminalMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidresult-offer-de");
        language.switchTo(script, TAG, "en_us");
        script.server(TAG + "arm the moment MIXING", (server, context) -> {
                    reached = Moment.NONE;
                    armed = Moment.MIXING;
                })
                .client(TAG + "accept the offer with a real click", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.terminalConfirmButton(terminalScreen(context), true)))
                .serverUntil(TAG + "wait until the fill request and the chocolate order are in", this::offerAccepted,
                        SCREEN_TIMEOUT_TICKS);
        closeTerminal(script);
    }

    private boolean offerAccepted(MinecraftServer server, VisualContext context) {
        check();
        WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
        List<RetrievalRequest<ItemKey, BlockPos>> requests = controller.openRequests();
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders().stream()
                .filter(ProductionOrder::makesFluid).toList();
        if (requests.isEmpty() || orders.isEmpty())
            return false;
        if (requests.size() != 1 || requests.getFirst().kind() != RequestKind.FILL
                || requests.getFirst().requested() != ASKED_BUCKETS)
            throw new VisualTestException("the accepted offer made the requests " + requests);
        if (orders.size() != 1 || !orders.getFirst().resultFluid().equals(Optional.of(CHOCOLATE_ID))
                || orders.getFirst().resultAmount() != MADE_MB || !orders.getFirst().isOpen())
            throw new VisualTestException("the accepted offer made the fluid orders " + orders);
        ProductionOrder<ItemKey, RackPosition> order = orders.getFirst();
        int runs = MADE_MB / RUN_MB;
        if (order.outstanding(ItemKey.of(Items.SUGAR)) != runs * PER_RUN_ITEMS
                || order.outstanding(ItemKey.of(Items.COCOA_BEANS)) != runs * PER_RUN_ITEMS)
            throw new VisualTestException("the chocolate order does not fetch " + runs + " runs: " + order);
        madeOrder = order.id();
        LOGGER.info(PREFIX + TAG + "CHECK PASS one fill request for {} buckets and one order making {} mB of chocolate "
                + "in {} runs: {}", ASKED_BUCKETS, MADE_MB, runs, order);
        return true;
    }

    // --- chapter 4: making it, the frozen moments, a save and rejoin while the crane carries ------------------------

    private void makingChapter(VisualScript script) {
        script.serverUntil(TAG + "wait until the mixer works in the Basin and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.MIXING;
                        }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen mixer", FluidResultVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS)
                .camera(MIXER_VIEW)
                .shot("fluidresult-mixing");
        freezeAt(script, Moment.COLLECT, "the crane carries collected chocolate out of the intake");
        script.camera(COLLECT_VIEW)
                .shot("fluidresult-collect")
                .server(TAG + "CHECK the crane carries collected chocolate and the order has not counted it",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            StackerCraneBlockEntity crane = crane(level, context.origin());
                            TransportJob<ItemKey, RackPosition> job = crane.currentJob().orElseThrow();
                            savedCollect = job.id();
                            savedCollectMb = crane.tank().millibuckets();
                            producedAtSave = madeOrder(level, context.origin()).produced();
                            LOGGER.info(PREFIX + "{}CHECK PASS the crane carries {} mB of chocolate on collect {} from "
                                    + "the intake; the order counts {} mB so far", TAG, savedCollectMb, savedCollect,
                                    producedAtSave);
                        })
                // The goggle summary is synced under a game-time throttle the frozen ticks hold back.
                .server(TAG + "sync the station's goggle summary the frozen ticks hold back", (server, context) -> {
                    WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
                    station.onGoggleObserved();
                    station.sendData();
                })
                .until(TAG + "the client knows the station's fluid order",
                        context -> !clientMaker(context).productionSummary().fluidOrders().isEmpty(),
                        SYNC_TIMEOUT_TICKS);
        makerGoggles(script, "fluidresult-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        makerGoggles(script, "fluidresult-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");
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
                .server(TAG + "CHECK the collect and the order came back", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the crane after the rejoin");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS after the rejoin the chocolate order is open again");
                })
                .freeze(false)
                .serverUntil(TAG + "wait until the five filled buckets are in the terminal", this::served,
                        ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK the made chocolate completed its order once", (server, context) -> {
                    check();
                    ProductionOrder<ItemKey, RackPosition> order = madeOrder(server.overworld(), context.origin());
                    if (order.state() != ProductionOrderState.COMPLETE || order.produced() != MADE_MB
                            || landed != MADE_MB || producedTotal() != landed)
                        throw new VisualTestException("the chocolate order is " + order.state() + " with "
                                + order.produced() + " mB; the crane landed " + landed + " mB, the orders count "
                                + producedTotal());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the order made {} mB of chocolate in {} recipes, credited "
                            + "once with the {} mB the crane landed from the intake; {} buckets filled", MADE_MB,
                            recipes, landed, filledBuckets);
                });
        openTerminal(script, "the filled buckets", screen -> true);
        script.client(TAG + "park the mouse", FluidResultVisualScenario::parkTerminalMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidresult-served");
        closeTerminal(script);
    }

    private boolean carriesSavedCollect(StackerCraneBlockEntity crane) {
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.id().equals(savedCollect)).isPresent() && crane.tank().millibuckets() == savedCollectMb
                && crane.tank().fluid().equals(Optional.of(chocolate()));
    }

    private boolean served(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity crane = crane(level, dock);
        if (++progressPolls % PROGRESS_LOG_TICKS == 0)
            LOGGER.info(PREFIX + TAG + "making: {} recipes, landed {} mB, filled {}, bay {} mB, intake {} mB, crane {} "
                    + "mB {} {}, orders {}, reason {}", recipes, landed, filledBuckets,
                    bay(level, dock, CHOCOLATE_BAY).millibuckets(), intake(level, dock).buffer().millibuckets(),
                    crane.tank().millibuckets(), crane.craneState().phase(), crane.currentJob().orElse(null),
                    controller.openProductionOrders(), controller.lastPlanReason().orElse(null));
        return terminal(level, dock).bufferedItems().count(chocolateBucketKey()) == ASKED_BUCKETS
                && controller.openRequests().isEmpty() && controller.openProductionOrders().isEmpty()
                && crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE;
    }

    private void makerGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, MAKER_GOGGLES, label, pos -> pos.offset(MAKER_REL),
                context -> !clientMaker(context).productionSummary().fluidOrders().isEmpty(), context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(MAKER_REL));
                    List<String> rows = clientMaker(context).fluidOrderGoggleRows().stream()
                            .map(row -> row.component().getString()).toList();
                    if (rows.isEmpty())
                        throw new VisualTestException("the station shows no fluid order row");
                    for (String row : rows)
                        GoggleShots.requireLine(lines, row);
                    String chocolateName = chocolate().hoverName().getString();
                    if (!rows.getFirst().contains(chocolateName))
                        throw new VisualTestException("the fluid order row '" + rows.getFirst() + "' does not name "
                                + chocolateName);
                    if (code.equals("en_us"))
                        englishGoggleRows = rows;
                    else if (rows.getFirst().equals(englishGoggleRows.getFirst()))
                        throw new VisualTestException("'" + rows.getFirst() + "' is no translation");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the station's goggles in {} show the fluid order: {}", code,
                            rows);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- chapter 5: a chain whose chocolate is made first ------------------------------------------------------------

    private void chainChapter(VisualScript script) {
        String[] seen = {"nothing"};
        script.server(TAG + "CHECK the bays hold no chocolate, then the empty buckets leave the warehouse",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            BlockPos dock = context.origin();
                            long stored = controller(level, dock).fluidStockIndex().count(chocolate());
                            if (stored != 0L || bay(level, dock, CHOCOLATE_BAY).millibuckets() != 0)
                                throw new VisualTestException("the bays still hold " + stored + " mB of chocolate");
                            IItemHandler chest = level.getCapability(Capabilities.ItemHandler.BLOCK,
                                    chestOf(layout(dock), EMPTIES), null);
                            if (chest == null)
                                throw new VisualTestException("the empties chest is gone");
                            int taken = 0;
                            for (int slot = 0; slot < chest.getSlots(); slot++)
                                if (chest.getStackInSlot(slot).is(Items.BUCKET))
                                    taken += chest.extractItem(slot, chest.getStackInSlot(slot).getCount(), false)
                                            .getCount();
                            if (taken != EMPTY_BUCKETS - ASKED_BUCKETS)
                                throw new VisualTestException("the empties chest held " + taken + " buckets");
                            baseItems = SceneItemCensus.plus(baseItems, bucket(), -taken);
                            LOGGER.info(PREFIX + TAG + "CHECK PASS the bays hold 0 mB of chocolate; declared: {} empty "
                                    + "buckets taken out of the warehouse", taken);
                        })
                .serverUntil(TAG + "wait until the warehouse has no empty bucket",
                        (server, context) -> controller(server.overworld(), context.origin()).countOf(bucket()) == 0L,
                        SYNC_TIMEOUT_TICKS);
        openTerminal(script, "the Bar of Chocolate", screen -> screen.hasStock() && screen.entry(bar()).isPresent());
        script.client(TAG + "scroll the requested amount to " + BARS,
                        context -> TerminalOrder.scrollAmount(context, NAME, BARS))
                .waitTicks(SETTLE_TICKS)
                .server(TAG + "arm the moment CHAIN_POUR", (server, context) -> {
                    reached = Moment.NONE;
                    armed = Moment.CHAIN_POUR;
                })
                .client(TAG + "click the Bar of Chocolate cell", context -> TerminalOrder.clickCell(context, NAME,
                        bar()));
        ArmVisualScenario.untilOrFail(script, TAG + "the terminal says the bars are being produced", context -> {
            Optional<Component> line = TerminalOrder.terminalScreen(context).feedbackLine();
            line.ifPresent(shown -> seen[0] = shown.getString());
            return line.filter(shown -> TerminalOrder.isProducingSentence(shown.getString(), BARS)).isPresent();
        }, SCREEN_TIMEOUT_TICKS, context -> "the terminal said '" + seen[0] + "', not the producing sentence");
        script.server(TAG + "CHECK the chain: the chocolate is made first and the press line goes by tank",
                FluidResultVisualScenario::assertChain);
        closeTerminal(script);
        script.serverUntil(TAG + "wait until the crane pours into the press station and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.CHAIN_POUR;
                        }, ORDER_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen pour", FluidResultVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS)
                .camera(POUR_VIEW)
                .shot("fluidresult-chain-pour")
                .freeze(false)
                .serverUntil(TAG + "wait until the bars are made and the warehouse is at rest", this::barsDone,
                        ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK the chain's end", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    int left = bay(level, context.origin(), CHOCOLATE_BAY).millibuckets();
                    if (left != RUN_MB - BARS * PER_BAR_MB || landed != MADE_MB + RUN_MB || producedTotal() != landed)
                        throw new VisualTestException("after the chain the bay holds " + left + " mB, the crane "
                                + "landed " + landed + " mB and the orders count " + producedTotal());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS {} bars pressed from chocolate made first ({} mB in one run)"
                            + "; {} mB stay in the bay as stock", barsPressed, RUN_MB, left);
                })
                .camera(PRESS_VIEW)
                .shot("fluidresult-bars");
    }

    private static void assertChain(MinecraftServer server, VisualContext context) {
        List<ProductionOrder<ItemKey, RackPosition>> open = controller(server.overworld(), context.origin())
                .openProductionOrders();
        List<ProductionOrder<ItemKey, RackPosition>> roots = open.stream().filter(order -> !order.makesFluid())
                .toList();
        List<ProductionOrder<ItemKey, RackPosition>> steps = open.stream().filter(ProductionOrder::makesFluid)
                .toList();
        if (roots.size() != 1 || !roots.getFirst().itemResult().equals(Optional.of(bar()))
                || roots.getFirst().resultAmount() != BARS)
            throw new VisualTestException("the bar orders are " + roots);
        if (steps.size() != 1 || !steps.getFirst().isStep()
                || !steps.getFirst().resultFluid().equals(Optional.of(CHOCOLATE_ID))
                || steps.getFirst().resultAmount() != RUN_MB)
            throw new VisualTestException("the chocolate step is " + steps);
        List<SupplyLine<ItemKey>> fluidLines = roots.getFirst().lines().stream().filter(SupplyLine::isFluid).toList();
        if (fluidLines.size() != 1 || !fluidLines.getFirst().isTank())
            throw new VisualTestException("the press order's chocolate lines are not one tank line: " + fluidLines);
        LOGGER.info(PREFIX + TAG + "CHECK PASS the chain: {} bars at the press, its chocolate line by tank, and a step "
                + "making {} mB of chocolate first", BARS, RUN_MB);
    }

    private boolean barsDone(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity crane = crane(level, dock);
        if (++progressPolls % PROGRESS_LOG_TICKS == 0)
            LOGGER.info(PREFIX + TAG + "chain: {} recipes, {} bars, landed {} mB, bay {} mB, orders {}, reason {}",
                    recipes, barsPressed, landed, bay(level, dock, CHOCOLATE_BAY).millibuckets(),
                    controller.openProductionOrders(), controller.lastPlanReason().orElse(null));
        return barsPressed == BARS && controller.openProductionOrders().isEmpty() && controller.openRequests().isEmpty()
                && crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE
                && crane.tank().isEmpty();
    }

    // --- the per-tick watch: ledger, rules and frozen moments ----------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        for (int slot : new int[] {HOTBAR_SUGAR, HOTBAR_COCOA, HOTBAR_MILK, HOTBAR_CHOCOLATE})
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        baseItems = items(level, dock);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, baseItems);
        baseSugar = baseItems.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        baseCocoa = baseItems.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        baseChocolateBuckets = baseItems.getOrDefault(chocolateBucketKey(), 0L);
        baseMilk = fluid.getOrDefault(milk(), 0L);
        baseChocolate = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        if (baseMilk != MILK_MB || baseChocolate != 0L || baseItems.getOrDefault(bucket(), 0L) != EMPTY_BUCKETS)
            throw new VisualTestException("the baseline is not the built scene: " + SceneItemCensus.describe(baseItems)
                    + " / " + SceneFluidCensus.describe(fluid));
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {}", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Every server tick: the rejoin check, the job rules, the collects the crane lands, the item and fluid ledger, the
     * fluid orders against the landings, then the armed moment, if reached, freezes the ticks.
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
        if (crane == null || controller == null)
            throw new VisualTestException("the dock or the controller is gone");
        ServerLevel saved = levelAtSave;
        if (saved != null && saved != level) {
            levelAtSave = null;
            UUID order = madeOrder;
            Optional<ProductionOrder<ItemKey, RackPosition>> found = controller.productionOrders().stream()
                    .filter(candidate -> candidate.id().equals(order)).findFirst();
            if (!carriesSavedCollect(crane) || found.isEmpty() || !found.get().isOpen()
                    || found.get().produced() != producedAtSave)
                throw new VisualTestException("on the first tick after the rejoin the crane holds "
                        + crane.tank().millibuckets() + " mB of " + crane.tank().fluid() + " on " + crane.currentJob()
                        + " (saved: collect " + savedCollect + " with " + savedCollectMb + " mB) and the order is "
                        + found);
            rejoinChecked = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS on the first tick after the rejoin (game time {}) the crane carries "
                    + "the same {} mB of chocolate on collect {}, the order still counts {} mB", level.getGameTime(),
                    savedCollectMb, savedCollect, producedAtSave);
        }

        // Jobs: every FILL here fills chocolate, and when one first shows the chocolate bay already holds all it fills;
        // a collect of chocolate lands once it is no longer the job.
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        job.filter(running -> running.type() == JobType.FILL && fillsSeen.add(running.id())).ifPresent(fill -> {
            int inBay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(CHOCOLATE_BAY))
                    .millibuckets();
            if (inBay < fill.plannedAmount() * BUCKET_MB)
                throw new VisualTestException("a FILL job of " + fill.plannedAmount() + " buckets starts while the "
                        + "chocolate bay holds " + inBay + " mB: " + fill);
            LOGGER.info(PREFIX + TAG + "FILL job {} of {} buckets starts with {} mB of chocolate in the bay", fill.id(),
                    fill.plannedAmount(), inBay);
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
        long bars = items.getOrDefault(bar(), 0L);
        if (bars < barsPressed)
            throw new VisualTestException("bars of chocolate left the scene: " + bars + " after " + barsPressed);
        barsPressed = bars;
        long usedSugar = baseSugar - items.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        long usedCocoa = baseCocoa - items.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        if (usedSugar != usedCocoa || usedSugar < recipes)
            throw new VisualTestException("the scene used " + usedSugar + " sugar and " + usedCocoa
                    + " cocoa beans (after " + recipes + " recipes)");
        recipes = usedSugar;
        long filled = items.getOrDefault(chocolateBucketKey(), 0L) - baseChocolateBuckets;
        filledBuckets = filled;
        Map<ItemKey, Long> expected = SceneItemCensus.plus(baseItems, ItemKey.of(Items.SUGAR), -usedSugar);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.COCOA_BEANS), -usedSugar);
        expected = SceneItemCensus.plus(expected, bar(), bars);
        expected = SceneItemCensus.plus(SceneItemCensus.plus(expected, bucket(), -filled), chocolateBucketKey(),
                filled);
        if (!items.equals(expected))
            throw new VisualTestException("items changed beyond the recipes, bars and fills: "
                    + SceneItemCensus.describe(items) + ", the ledger says " + SceneItemCensus.describe(expected));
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
        if (chocolateNow + PER_BAR_MB * bars != baseChocolate + made)
            throw new VisualTestException("chocolate does not add up: the scene holds " + chocolateNow + " mB (start "
                    + baseChocolate + ") after " + recipes + " recipes made " + made + " mB and " + bars
                    + " bars were pressed");

        // Fluid orders: never above their amount, never above what the crane landed.
        for (ProductionOrder<ItemKey, RackPosition> order : controller.productionOrders()) {
            if (!order.makesFluid())
                continue;
            if (order.produced() > order.resultAmount())
                throw new VisualTestException("the fluid order " + order.id() + " counts " + order.produced()
                        + " mB of " + order.resultAmount());
            producedSeen.merge(order.id(), order.produced(), Math::max);
        }
        if (producedTotal() > landed + inFlight)
            throw new VisualTestException("the fluid orders count " + producedTotal() + " mB, the crane landed "
                    + landed + " mB from the intake (" + inFlight + " mB landing now)");

        // The armed moment.
        CranePhase phase = crane.craneState().phase();
        long now = level.getGameTime();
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
            case CHAIN_POUR -> job.filter(running -> running.type() == JobType.POUR
                    && running.target().equals(PRESS_STATION)).isPresent() && phase == CranePhase.DROP
                    && inPhase >= Math.max(1, WareworksConfig.transferTicks() / 2);
            case NONE -> false;
        };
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
        long expectedRecipes = (long) (MADE_MB + RUN_MB) / PER_RECIPE_MB;
        if (recipes != expectedRecipes || barsPressed != BARS || filledBuckets != ASKED_BUCKETS
                || landed != MADE_MB + RUN_MB || producedTotal() != landed || producedSeen.size() != 2)
            throw new VisualTestException("the run ends with " + recipes + " recipes (expected " + expectedRecipes
                    + "), " + barsPressed + " bars, " + filledBuckets + " filled buckets, " + landed + " mB landed, "
                    + producedSeen + " produced");
        LOGGER.info(PREFIX + TAG + "CHECK PASS over {} server ticks: {} mixer recipes made {} mB of chocolate from {} mB "
                + "of milk, the crane landed {} mB from the Fluid Intake and the two fluid orders counted exactly that, "
                + "{} buckets filled, {} bars pressed", running.ticks(), recipes, PER_RECIPE_MB * recipes,
                PER_RECIPE_MB * recipes, landed, filledBuckets, barsPressed);
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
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
                .until(TAG + "the client sees the frozen moment " + moment, FluidResultVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS);
    }

    private static boolean clientFrozen(VisualContext context) {
        return context.minecraft().level != null && context.minecraft().level.tickRateManager().isFrozen();
    }

    /** The items of the scene, with what the Basins made and have not dropped yet. */
    private Map<ItemKey, Long> items(ServerLevel level, BlockPos dock) {
        return ChocolateHallLayout.items(level, dock, censusBox);
    }

    // --- the terminal ------------------------------------------------------------------------------------------------

    private static void openTerminal(VisualScript script, String what, java.util.function.Predicate<
            WarehouseTerminalScreen> ready) {
        script.camera(AT_TERMINAL)
                .server(TAG + "open the terminal screen", (server, context) -> {
                    if (!(context.minecraft().screen instanceof WarehouseTerminalScreen)
                            && !terminal(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the terminal screen could not be opened");
                })
                .until(TAG + "the terminal shows " + what,
                        context -> context.minecraft().screen instanceof WarehouseTerminalScreen screen
                                && ready.test(screen), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
    }

    private static void closeTerminal(VisualScript script) {
        script.client(TAG + "close the terminal screen", FluidResultVisualScenario::closeScreen)
                .until(TAG + "wait until the terminal screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS);
    }

    /** Turns the amount field to {@code buckets} with the real wheel. */
    private static void amount(VisualScript script, int buckets) {
        ArmVisualScenario.untilOrFail(script, TAG + "turn the amount field to " + buckets, context -> {
            var input = ScreenInput.terminalAmount(terminalScreen(context));
            int state = input.getState();
            if (state == buckets)
                return true;
            ScreenInput.scroll(context.minecraft(), ScreenInput.centre(input), state < buckets ? 1 : -1);
            return false;
        }, SCREEN_TIMEOUT_TICKS, context -> "the amount field shows "
                + ScreenInput.terminalAmount(terminalScreen(context)).getState());
    }

    private static Optional<TerminalFluids.Row> row(WarehouseTerminalScreen screen) {
        return screen.visibleFluids().stream().filter(found -> found.fluid().equals(chocolate())).findFirst();
    }

    private static ScreenInput.Point chocolateCell(WarehouseTerminalScreen screen) {
        List<TerminalFluids.Row> fluids = screen.visibleFluids();
        for (int index = 0; index < fluids.size(); index++)
            if (fluids.get(index).fluid().equals(chocolate()))
                return ScreenInput.terminalFluidCell(screen, index);
        throw new VisualTestException("the terminal shows no chocolate cell: " + fluids);
    }

    private static void checkNothingRequested(MinecraftServer server, VisualContext context) {
        WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
        if (!controller.openRequests().isEmpty() || !controller.openProductionOrders().isEmpty())
            throw new VisualTestException("asking made " + controller.openRequests().size() + " requests and "
                    + controller.openProductionOrders().size() + " production orders");
    }

    private static List<Component> tooltipAtMouse(VisualContext context, WarehouseTerminalScreen screen) {
        Minecraft minecraft = context.minecraft();
        var window = minecraft.getWindow();
        int x = (int) (minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth());
        int y = (int) (minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight());
        return screen.tooltipAt(x, y);
    }

    private static List<String> strings(List<Component> lines) {
        return lines.stream().map(Component::getString).toList();
    }

    private static void parkTerminalMouse(VisualContext context) {
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(2, 2));
    }

    /** The cursor in the window's title row: on no tab, cell, slot or line. */
    private static void parkProductionMouse(VisualContext context) {
        WarehouseProductionScreen screen = productionScreen(context);
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 120.0,
                screen.getGuiTop() + 6.0));
    }

    private static WarehouseTerminalScreen terminalScreen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseTerminalScreen screen)
            return screen;
        throw new VisualTestException("the terminal screen is not open (screen: " + context.minecraft().screen + ")");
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


    // --- build (server thread) ---------------------------------------------------------------------------------------

    private void placeMotors(MinecraftServer server, VisualContext context) {
        BlockPos dock = ChocolateHallLayout.clearAndPlaceMotors(server, context);
        origin = dock;
        censusBox = ChocolateHallLayout.censusBox(dock);
    }

    /** The crane gets a Crane Fluid Tank; the press station gets 250 mB of chocolate -> 1 Bar of Chocolate. */
    private static void configure(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        StackerCraneBlockEntity crane = crane(level, dock);
        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        if (!crane.hasTank())
            throw new VisualTestException("the crane took no tank");
        WarehouseProductionBlockEntity press = station(level, dock, PRESS_STATION_REL);
        if (press.editFluidCell(0, 0, CHOCOLATE_ID, PER_BAR_MB) != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || !press.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, bar(), 1))
            throw new VisualTestException("the press station refused its pattern");
        LOGGER.info(PREFIX + TAG + "the crane has a Crane Fluid Tank; the press makes 1 Bar of Chocolate of {} mB",
                PER_BAR_MB);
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
        player.getInventory().selected = 8;
        player.inventoryMenu.broadcastChanges();
    }

    private ProductionOrder<ItemKey, RackPosition> madeOrder(ServerLevel level, BlockPos dock) {
        UUID id = madeOrder;
        return controller(level, dock).productionOrders().stream().filter(order -> order.id().equals(id)).findFirst()
                .orElseThrow(() -> new VisualTestException("the chocolate order " + id + " is gone"));
    }
}
