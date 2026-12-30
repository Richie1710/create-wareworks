package dev.wareworks.dev;

import static dev.wareworks.dev.ChocolateHallLayout.AISLE;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_BAY;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_ID;
import static dev.wareworks.dev.ChocolateHallLayout.MAKER_REL;
import static dev.wareworks.dev.ChocolateHallLayout.MILK_BAY;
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
import static dev.wareworks.dev.ChocolateHallLayout.burner;
import static dev.wareworks.dev.ChocolateHallLayout.chocolate;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucket;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucketKey;
import static dev.wareworks.dev.ChocolateHallLayout.clientMaker;
import static dev.wareworks.dev.ChocolateHallLayout.controller;
import static dev.wareworks.dev.ChocolateHallLayout.crane;
import static dev.wareworks.dev.ChocolateHallLayout.heat;
import static dev.wareworks.dev.ChocolateHallLayout.layout;
import static dev.wareworks.dev.ChocolateHallLayout.maker;
import static dev.wareworks.dev.ChocolateHallLayout.milk;
import static dev.wareworks.dev.ChocolateHallLayout.milkId;
import static dev.wareworks.dev.ChocolateHallLayout.overflowChocolate;
import static dev.wareworks.dev.ChocolateHallLayout.station;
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
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;

import dev.wareworks.client.gui.WarehouseStockKeeperScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperMenuLayout;
import dev.wareworks.content.station.StockKeeperScreenState;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlock;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.RuleUnit;
import dev.wareworks.core.stock.StockRule;
import dev.wareworks.core.stock.StockRuleStatus;
import dev.wareworks.core.terminal.BucketFormat;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Scenario "fluidrestock" (issue #83, ADR-097): a Warehouse Stock Keeper restocks through patterns that use fluids, in
 * the chocolate hall of {@code fluidresult} ({@link ChocolateHallLayout}).
 * <p>
 * The keeper is placed from its item with a real click on a free rack of the left wall and opened with an empty hand.
 * Row 0 gets a chocolate bucket by cursor (a FLUID row) and row 1 a Bar of Chocolate; their minimums, 2000 mB and 4,
 * are set by real wheel notches on the minimum fields (plan P14: the screen has no text input; a FLUID row steps a
 * bucket per notch). Only then do the two stations get their patterns (milk, sugar and cocoa beans -> 1000 mB of
 * chocolate; 250 mB of chocolate -> 1 Bar of Chocolate), so the first restock pass that can order sees the whole
 * minimum. The patterns are written on the server, not by clicks: the pattern screens and their fluid cells are the
 * subject of {@code fluidresult} and {@code fluidpattern}, and one server step keeps a restock pass from seeing one
 * pattern without the other (recorded in ADR-097). Acts:
 * <ol>
 *   <li>(a) row 0 orders 2000 mB of chocolate as one restock fluid order while row 1 waits because no chocolate is
 *       stocked yet ("Missing: Chocolate"); frozen moments of the mixer and of the crane carrying collected chocolate,
 *       the station's goggles. This is the "fluid missing" answer, not D9's called-for: called-for is judged on the
 *       pipeline (as ADR-027 for items), so row 0 stops calling for chocolate as soon as its own order is open.
 *       Called-for is pinned by the GameTests {@code calledForFluidBlocksTheItemRow} and
 *       {@code openFluidOrderEndsTheCalledFor};</li>
 *   <li>(b) a save, quit and rejoin while the crane carries the collected chocolate: on the first tick of the new server
 *       the same collect, the same restock order with its flag and nothing more credited;</li>
 *   <li>(c) row 1 orders bars once chocolate is stocked, their chocolate poured by tank (frozen pour). Since row 0's
 *       open order covers its minimum in the pipeline, the bar row may take chocolate the first collects landed and
 *       order in parts; row 0 makes up what the bars took, and the run ends with four bars, the first order complete
 *       with 2000 mB, both rows satisfied. A reorder of row 0 asks for its exact shortfall, which need not be a whole
 *       mixer run; the run's surplus is landed in the bay without an order to credit ({@link FluidRestockSettlement});
 *       </li>
 *   <li>(d) the milk bay emptied (declared) and row 0's minimum raised by two notches: the row waits for the milk
 *       ("Missing: Milk") and orders nothing (English, German, Spanish);</li>
 *   <li>(e) the Crane Fluid Tank taken out with a real wrench click: the row reads "no tank crane" and orders nothing
 *       (English, German).</li>
 * </ol>
 * On <b>every server tick</b> from the baseline to the end of act (e) ({@link ServerTickWatch}): milk, chocolate, sugar, cocoa beans and bars against one ledger
 * (the Basins' spout and overflow buffers included), every fluid order's {@code Produced} monotone, within its amount
 * and never above what the crane landed from the intake, at most one open restock order per row, every order a restock
 * order started while its row reads that it orders, and no {@code FILL} job.
 * <p>
 * Grep {@code fluidrestock: ALL CHECKS PASSED in English and German} and {@code [WareworksVisual] PASSED: 13 shots}.
 */
public final class FluidRestockVisualScenario implements VisualScenario {
    public static final String NAME = "fluidrestock";

    private static final String WORLD_FOLDER = "wareworks_visual_fluidrestock";
    private static final String TAG = NAME + ": ";

    /** A free rack of the left wall for the keeper (fluidresult leaves position 3 empty on both levels). */
    static final RackPosition KEEPER = RackPosition.of(3, 0, Side.LEFT);
    private static final BlockPos KEEPER_REL = new BlockPos(-1, 0, -3);
    private static final ArmVisualScenario.Click KEEPER_CLICK = RealClicks.click("the keeper with an empty hand",
            KEEPER_REL, Direction.EAST, new Vec3(0.5, 1.6, 0.0));

    private static final int CHOCOLATE_ROW = 0;
    private static final int BAR_ROW = 1;
    private static final long CHOCOLATE_MINIMUM_MB = 2000L;
    private static final long RAISED_MINIMUM_MB = 4000L;
    private static final long BAR_MINIMUM = 4L;
    private static final long FLUID_STEP_MB = BucketFormat.BUCKET;

    private static final int HOTBAR_KEEPER = 0;
    private static final int HOTBAR_CHOCOLATE = 1;
    private static final int HOTBAR_BAR = 2;
    private static final int HOTBAR_WRENCH = 3;
    private static final int HOTBAR_CAKE = 4;
    private static final int HOTBAR_EMPTY = 8;
    private static final int PATTERN_SLOT = 0;

    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int OUTCOME_TIMEOUT_TICKS = 400;
    private static final int MOMENT_TIMEOUT_TICKS = 6000;
    private static final int ORDER_TIMEOUT_TICKS = 12000;
    private static final int LANGUAGE_TIMEOUT_TICKS = 1200;
    private static final int SETTLE_TICKS = 6;
    private static final int CLICK_GAP_TICKS = 3;
    private static final int MAX_SCROLL_STEPS = 12;
    private static final int PROGRESS_LOG_TICKS = 400;
    /** Ticks of a mixer's run after which its head is down in the Basin. */
    private static final int MIXER_DOWN_TICKS = 15;
    private static final long RUN_TIMEOUT_MILLIS = 25L * 60L * 1000L;

    private static final double DOCK_TOP = WarehouseRailBlock.HEIGHT_PIXELS / 16.0;
    private static final Vec3 DOCK_STRIP = new Vec3(0.88, DOCK_TOP, 0.5);
    private static final Vec3 DOCK_CLICK_EYE = new Vec3(2.6, 2.8, 0.0);

    private static final CameraView HALL = CameraView.of("hall", 7.5, 6.5, 3.5, 0.5, 0.5, -5.0);
    /** In the aisle beside the keeper, inside the container range. */
    private static final CameraView MIXER_VIEW = CameraView.of("mixer", 7.0, 4.0, -1.5, 2.0, 1.5, -4.0);
    private static final CameraView COLLECT_VIEW = CameraView.of("collect", 0.5, 3.2, 1.8, 0.5, 0.8, -3.0);
    /** From above the pump's cog, at the station's top face (the pump covers its back face), as in fluidresult. */
    private static final CameraView MAKER_GOGGLES = CameraView.of("goggles-maker", 2.6, 4.6, -6.6, 1.5, 3.0, -5.5);
    private static final CameraView POUR_VIEW = CameraView.of("pour", 0.5, 3.4, -11.5, -0.5, 2.4, -7.0);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, MIXING, COLLECT, BARS_POUR
    }

    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    /** From the milk bay's emptying to the end: no production order may exist. */
    @Nullable
    private volatile ServerTickWatch quietWatch;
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
    private volatile long baseMilk;
    private long baseChocolate;
    private volatile long recipes;
    private volatile long barsPressed;
    /** Chocolate the crane collected from the intake, per collect job, at the most its tank held on that job. */
    private final Map<UUID, Integer> collecting = new HashMap<>();
    private volatile long landed;
    /** The largest {@code Produced} seen of every fluid order, kept after an order leaves the controller's list. */
    private final Map<UUID, Long> producedSeen = new HashMap<>();
    /** Every order seen, with what it makes and its amount. */
    private final Map<UUID, String> ordersSeen = new HashMap<>();
    /** Each chocolate order's asked amount in mB, for the settlement ({@link FluidRestockSettlement}). */
    private final Map<UUID, Long> chocolateOrders = new HashMap<>();
    private final Set<UUID> barOrders = new HashSet<>();
    /** Every order seen complete. */
    private final Set<UUID> completed = new HashSet<>();

    @Nullable
    private volatile UUID firstOrder;
    @Nullable
    private volatile UUID savedCollect;
    private volatile int savedCollectMb;
    private volatile long producedAtSave;
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;

    private volatile String englishMilkLine = "";
    private volatile String englishMilkMissing = "";
    private volatile String englishNoTankLine = "";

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fluidrestock run"))
                .server(TAG + "clear the area and place the motors", (server, context) -> {
                    BlockPos dock = ChocolateHallLayout.clearAndPlaceMotors(server, context);
                    origin = dock;
                    censusBox = ChocolateHallLayout.censusBox(dock);
                })
                .server(TAG + "build the aisle, the chocolate machine and the press", ChocolateHallLayout::build)
                .serverUntil(TAG + "wait until the warehouse knows every member and its stock",
                        ChocolateHallLayout::ready, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit the crane's tank", FluidRestockVisualScenario::fitTank)
                .server(TAG + "the player flies, wears goggles and holds the keeper, the row items, a wrench and a "
                        + "blaze cake", FluidRestockVisualScenario::equipPlayer);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CAKE, "the creative blaze cake",
                stack -> stack.is(AllItems.CREATIVE_BLAZE_CAKE.get()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the Blaze Burner with the creative blaze cake",
                ChocolateHallLayout.BURNER, Direction.WEST, new Vec3(-0.55, 1.8, 0.0)));
        script.serverUntil(TAG + "wait until the burner is creative and kindled",
                        (server, context) -> heat(server.overworld(), context.origin()) == HeatLevel.KINDLED,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK one real click with the cake made the burner creative", (server, context) -> {
                    if (!burner(server.overworld(), context.origin()).isCreative())
                        throw new VisualTestException("the burner is kindled but not creative");
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_CAKE, ItemStack.EMPTY);
                    player.inventoryMenu.broadcastChanges();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one real click with a creative blaze cake made the burner "
                            + "under the Basin creative");
                });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_KEEPER, "the Warehouse Stock Keeper",
                stack -> stack.is(WareworksBlocks.WAREHOUSE_STOCK_KEEPER.asItem()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the ground of the keeper's rack",
                KEEPER_REL.below(), Direction.UP, new Vec3(1.0, 2.2, 0.0)));
        script.serverUntil(TAG + "wait until the keeper stands facing the aisle and the warehouse knows it",
                        (server, context) -> keeperPlaced(server.overworld(), context.origin()), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the keeper was placed by the click", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_KEEPER, ItemStack.EMPTY);
                    player.inventoryMenu.broadcastChanges();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click placed the Stock Keeper at {} facing the "
                            + "aisle, a member of the warehouse", KEEPER);
                });
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(HALL).shot("fluidrestock-hall");
        if (pass != VisualPass.FLYWHEEL)
            return;
        rowsChapter(script);
        orderingChapter(script);
        rejoinChapter(script);
        barsChapter(script);
        milkChapter(script);
        tankChapter(script);
        script.client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English "
                + "and German (a Stock Keeper placed and filled with real clicks, a FLUID row of {} mB of chocolate "
                + "restocked through a fluid result pattern while the bar row waited until chocolate was stocked, the order kept "
                + "across a save and rejoin, {} bars restocked by tank, the row waiting for milk and for a tank crane "
                + "without ordering, item and fluid ledger exact on every tick)", CHOCOLATE_MINIMUM_MB, BAR_MINIMUM));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT, "recipes=%d bars=%d landed=%d moment=%s",
                recipes, barsPressed, landed, reached));
        ClientLevel level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
            status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                    .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                            + crane.tank().millibuckets() : "none");
        if (context.minecraft().screen instanceof WarehouseStockKeeperScreen keeper)
            for (int row : new int[] {CHOCOLATE_ROW, BAR_ROW})
                keeper.state().row(row).ifPresent(view -> status.append(" row").append(row).append('=')
                        .append(view.restock()).append('/').append(view.minimum()));
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- the rows: written with real clicks and wheel notches -----------------------------------------------------------

    private void rowsChapter(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, KEEPER_CLICK);
        script.until(TAG + "the keeper's screen is open and linked",
                        context -> context.minecraft().screen instanceof WarehouseStockKeeperScreen screen
                                && screen.state().linked() && !screen.state().rows().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
        itemIntoRow(script, HOTBAR_CHOCOLATE, "the chocolate bucket", ChocolateHallLayout::chocolateBucket,
                CHOCOLATE_ROW);
        itemIntoRow(script, HOTBAR_BAR, "the Bar of Chocolate", () -> AllItems.BAR_OF_CHOCOLATE.get(), BAR_ROW);
        script.server(TAG + "CHECK the chocolate row counts millibuckets, the bar row items", (server, context) -> {
            WarehouseStockKeeperBlockEntity keeper = keeper(server.overworld(), context.origin());
            if (keeper.rules().unitAt(CHOCOLATE_ROW) != RuleUnit.FLUID || keeper.rules().unitAt(BAR_ROW)
                    != RuleUnit.ITEMS)
                throw new VisualTestException("the rows count " + keeper.rules().unitAt(CHOCOLATE_ROW) + " and "
                        + keeper.rules().unitAt(BAR_ROW));
            LOGGER.info(PREFIX + TAG + "CHECK PASS row 0 (chocolate bucket) counts millibuckets, row 1 (bar) items");
        });
        scrollMinimum(script, CHOCOLATE_ROW, CHOCOLATE_MINIMUM_MB, FLUID_STEP_MB);
        scrollMinimum(script, BAR_ROW, BAR_MINIMUM, 1L);
        script.serverUntil(TAG + "the warehouse rules have the two minimums", (server, context) -> {
                    WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
                    return controller.fluidStockRules().ruleFor(chocolate()).map(StockRule::minimum)
                            .orElse(StockRule.UNSET) == CHOCOLATE_MINIMUM_MB
                            && controller.stockRules().ruleFor(bar()).map(StockRule::minimum)
                                    .orElse(StockRule.UNSET) == BAR_MINIMUM;
                }, SYNC_TIMEOUT_TICKS)
                .until(TAG + "both rows read 'no pattern' (no station has one yet)",
                        context -> outcome(context, CHOCOLATE_ROW) == RestockOutcome.NO_PATTERN
                                && outcome(context, BAR_ROW) == RestockOutcome.NO_PATTERN, OUTCOME_TIMEOUT_TICKS)
                .server(TAG + "CHECK the minimums arrived and nothing is ordered", (server, context) -> {
                    WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
                    if (!controller.productionOrders().isEmpty())
                        throw new VisualTestException("orders before any pattern: " + controller.productionOrders());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the server's rules: {} mB of chocolate, {} bars; both rows "
                            + "read NO_PATTERN and nothing is ordered", CHOCOLATE_MINIMUM_MB, BAR_MINIMUM);
                })
                .server(TAG + "put the row items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
    }

    /** Carries {@code item} from hotbar slot {@code hotbar} onto the item cell of {@code row} and back. */
    private static void itemIntoRow(VisualScript script, int hotbar, String what, Supplier<Item> item, int row) {
        script.client(TAG + "pick up " + what + " from hotbar slot " + hotbar, context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.hotbarSlot(keeperScreen(context), hotbar)))
                .until(TAG + what + " hangs on the mouse",
                        context -> keeperScreen(context).getMenu().getCarried().is(item.get()), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click row " + row + "'s item cell with " + what, context -> ScreenInput.click(
                        context.minecraft(), ScreenInput.keeperItemCell(keeperScreen(context), row)))
                .until(TAG + "the server wrote " + what + " into row " + row,
                        context -> keeperScreen(context).state().row(row)
                                .filter(view -> view.key().equals(Optional.of(ItemKey.of(item.get())))).isPresent(),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put " + what + " back", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(keeperScreen(context), hotbar)))
                .until(TAG + what + " is back in its slot",
                        context -> keeperScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    /**
     * Wheel notches on row {@code row}'s minimum until it reads {@code target}, one notch per answer of the server; the
     * notch count is worked out from the number read before the first notch (an "off" number takes one notch to 0) and
     * checked at the end (plan P14).
     */
    private static void scrollMinimum(VisualScript script, int row, long target, long step) {
        long[] sentAt = {Long.MIN_VALUE};
        int[] notches = {0, -1};
        script.until(TAG + "turn row " + row + "'s minimum to " + target + " with the wheel", context -> {
            WarehouseStockKeeperScreen screen = keeperScreen(context);
            long shown = screen.state().row(row).map(StockKeeperScreenState.RowView::minimum).orElse(StockRule.UNSET);
            if (notches[1] < 0) {
                long from = shown == StockRule.UNSET ? 0L : shown;
                notches[1] = (shown == StockRule.UNSET ? 1 : 0) + (int) (Math.abs(target - from) / step);
                LOGGER.info(PREFIX + TAG + "row {} reads {} before the wheel: {} notches to {}", row, shown,
                        notches[1], target);
            }
            if (shown == target)
                return true;
            if (shown != sentAt[0]) {
                sentAt[0] = shown;
                notches[0]++;
                ScreenInput.scroll(context.minecraft(), ScreenInput.keeperNumberField(screen, row,
                        StockKeeperMenuLayout.FIELD_MINIMUM), shown == StockRule.UNSET || shown < target ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_STEPS * 20).client(TAG + "CHECK row " + row + "'s minimum took the computed notches", context -> {
            if (notches[0] != notches[1])
                throw new VisualTestException("row " + row + " took " + notches[0] + " notches to " + target
                        + ", expected " + notches[1]);
            LOGGER.info(PREFIX + TAG + "CHECK PASS {} wheel notches set row {}'s minimum to {}", notches[0], row,
                    target);
        });
    }

    // --- act (a): row 0 orders the chocolate, row 1 waits for it ---------------------------------------------------------

    private void orderingChapter(VisualScript script) {
        script.server(TAG + "the two stations get their patterns", FluidRestockVisualScenario::writePatterns)
                .until(TAG + "row 0 orders and row 1 waits for the chocolate",
                        context -> outcome(context, CHOCOLATE_ROW).isOrdering()
                                && keeperScreen(context).state().row(BAR_ROW)
                                        .filter(view -> view.restock() == RestockOutcome.WAITING_FOR_FLUID
                                                && view.missingIngredient().equals(Optional.of(chocolateBucketKey())))
                                        .isPresent(), OUTCOME_TIMEOUT_TICKS)
                .server(TAG + "CHECK one restock order makes the chocolate", (server, context) -> {
                    check();
                    WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
                    List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders();
                    if (orders.size() != 1 || !orders.getFirst().isRestock()
                            || !orders.getFirst().made().equals(Made.fluid(CHOCOLATE_ID))
                            || orders.getFirst().resultAmount() != CHOCOLATE_MINIMUM_MB || !orders.getFirst().isOpen())
                        throw new VisualTestException("the keeper's orders are " + orders);
                    if (controller.fluidRestockOutcomeOf(chocolate()) != RestockOutcome.ORDER_OPEN
                            && controller.fluidRestockOutcomeOf(chocolate()) != RestockOutcome.ORDERED)
                        throw new VisualTestException("the chocolate row reads "
                                + controller.fluidRestockOutcomeOf(chocolate()));
                    firstOrder = orders.getFirst().id();
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one restock order makes {} mB of chocolate ({}); the bar row "
                            + "waits for the chocolate", CHOCOLATE_MINIMUM_MB, orders.getFirst().id());
                })
                .client(TAG + "rest the cursor on the bar row", context -> ScreenInput.hover(context.minecraft(),
                        ScreenInput.keeperItemCell(keeperScreen(context), BAR_ROW)))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the bar row's tooltip", context -> {
                    List<String> tooltip = keeperTooltip(context, BAR_ROW);
                    requireLine(tooltip, restockLine(RestockOutcome.WAITING_FOR_FLUID));
                    requireLine(tooltip, missingLine(chocolate()));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the bar row's tooltip: {}", tooltip);
                })
                .shot("fluidrestock-keeper-ordering");
        closeScreen(script);
        script.server(TAG + "arm the moment MIXING", (server, context) -> {
                    reached = Moment.NONE;
                    armed = Moment.MIXING;
                })
                .serverUntil(TAG + "wait until the mixer works in the Basin and the ticks are frozen",
                        (server, context) -> {
                            check();
                            return reached == Moment.MIXING;
                        }, MOMENT_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen mixer", FluidRestockVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS)
                .camera(MIXER_VIEW)
                .shot("fluidrestock-mixing");
        freezeAt(script, Moment.COLLECT, "the crane carries collected chocolate out of the intake");
        script.camera(COLLECT_VIEW)
                .shot("fluidrestock-collect")
                .server(TAG + "CHECK the crane carries collected chocolate for the restock order", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    StackerCraneBlockEntity crane = crane(level, context.origin());
                    savedCollect = crane.currentJob().orElseThrow().id();
                    savedCollectMb = crane.tank().millibuckets();
                    producedAtSave = firstOrder(level, context.origin()).produced();
                    LOGGER.info(PREFIX + "{}CHECK PASS the crane carries {} mB of chocolate on collect {}; the restock "
                            + "order counts {} mB so far", TAG, savedCollectMb, savedCollect, producedAtSave);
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
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, MAKER_GOGGLES, "fluidrestock-goggles", pos -> pos.offset(MAKER_REL),
                context -> !clientMaker(context).productionSummary().fluidOrders().isEmpty(), context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(MAKER_REL));
                    List<String> rows = clientMaker(context).fluidOrderGoggleRows().stream()
                            .map(row -> row.component().getString()).toList();
                    if (rows.isEmpty())
                        throw new VisualTestException("the station shows no fluid order row");
                    for (String row : rows)
                        GoggleShots.requireLine(lines, row);
                    if (!rows.getFirst().contains(chocolate().hoverName().getString()))
                        throw new VisualTestException("the fluid order row '" + rows.getFirst() + "' does not name "
                                + "the chocolate");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the station's goggles show the restock order: {}", rows);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- act (b): a save, quit and rejoin while the crane carries -------------------------------------------------------

    private void rejoinChapter(VisualScript script) {
        script.server(TAG + "save the world while the crane carries the collected chocolate", (server, context) -> {
            check();
            StackerCraneBlockEntity crane = crane(server.overworld(), context.origin());
            if (!carriesSavedCollect(crane))
                throw new VisualTestException("the crane does not carry its collect at the save: "
                        + crane.tank().millibuckets() + " mB, job " + crane.currentJob());
            rejoinChecked = false;
            // Armed before the save: the bar row may order as soon as the first collect lands after the rejoin.
            reached = Moment.NONE;
            armed = Moment.BARS_POUR;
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
                .server(TAG + "CHECK the collect and the restock order came back", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the crane after the rejoin");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS after the rejoin the restock order is open again");
                });
        // No unfreeze here: the ticks run after the rejoin, and the bars' pour may already have frozen them.
    }

    // --- act (c): the bars, by tank, and both rows satisfied ------------------------------------------------------------

    private void barsChapter(VisualScript script) {
        script.serverUntil(TAG + "wait until the crane pours the bars' chocolate into the press station",
                        (server, context) -> {
                            check();
                            return reached == Moment.BARS_POUR;
                        }, ORDER_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen pour", FluidRestockVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the bar row's restock order pours its chocolate by tank", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    List<ProductionOrder<ItemKey, RackPosition>> bars = controller(level, context.origin())
                            .openProductionOrders().stream().filter(order -> order.made().equals(Made.item(bar())))
                            .toList();
                    if (bars.size() != 1 || !bars.getFirst().isRestock()
                            || bars.getFirst().lines().stream().noneMatch(line -> line.isFluid() && line.isTank()))
                        throw new VisualTestException("the bar orders are " + bars);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a restock order of {} bars has its chocolate poured by tank "
                            + "into the press station", bars.getFirst().resultAmount());
                })
                .camera(POUR_VIEW)
                .shot("fluidrestock-bars-pour")
                .freeze(false)
                .serverUntil(TAG + "wait until both rows are satisfied and the warehouse is at rest",
                        this::bothSatisfied, ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK what the restocks made", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    int inBay = bay(level, context.origin(), CHOCOLATE_BAY).millibuckets();
                    UUID first = firstOrder;
                    // A reorder of the chocolate row may ask for less than a run; its surplus stays in the bay.
                    Optional<String> settlement = settlement(inBay);
                    if (barsPressed != BAR_MINIMUM || inBay < CHOCOLATE_MINIMUM_MB || barOrders.isEmpty()
                            || chocolateOrders.size() < 2 || settlement.isPresent() || !completed.contains(first)
                            || producedSeen.getOrDefault(first, 0L) != CHOCOLATE_MINIMUM_MB
                            || landed != PER_RECIPE_MB * recipes)
                        throw new VisualTestException("after the restocks: " + barsPressed + " bars, " + inBay
                                + " mB in the bay, " + barOrders.size() + " bar orders, " + chocolateOrders.size()
                                + " chocolate orders, " + landed + " mB landed, " + producedTotal() + " mB credited, "
                                + recipes + " recipes" + settlement.map(why -> ": " + why).orElse(""));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the first chocolate order completed with {} mB; {} bars "
                            + "restocked in {} order(s), {} chocolate orders asked {} and made {} mB in {} recipes, "
                            + "credited once each ({} mB of whole runs beyond the credits); the bay holds {} mB again",
                            CHOCOLATE_MINIMUM_MB, barsPressed, barOrders.size(), chocolateOrders.size(),
                            chocolateOrders.values(), landed, recipes, landed - producedTotal(), inBay);
                });
        openKeeper(script, "both rows satisfied", context -> satisfied(context, CHOCOLATE_ROW)
                && satisfied(context, BAR_ROW));
        script.client(TAG + "rest the cursor on the title", FluidRestockVisualScenario::hoverTitle)
                .waitTicks(SETTLE_TICKS)
                .shot("fluidrestock-satisfied");
        closeScreen(script);
    }

    private boolean bothSatisfied(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity crane = crane(level, dock);
        if (++progressPolls % PROGRESS_LOG_TICKS == 0)
            LOGGER.info(PREFIX + TAG + "restocking: {} recipes, {} bars, landed {} mB, bay {} mB, rows {}/{}, orders {}",
                    recipes, barsPressed, landed, bay(level, dock, CHOCOLATE_BAY).millibuckets(),
                    controller.fluidRestockOutcomeOf(chocolate()), controller.restockOutcomeOf(bar()),
                    controller.openProductionOrders());
        // A met row says nothing: the controller keeps no outcome for it (applyRestockOutcomes).
        return controller.fluidRestockOutcomeOf(chocolate()) == RestockOutcome.NOT_GOVERNING
                && controller.restockOutcomeOf(bar()) == RestockOutcome.NOT_GOVERNING
                && controller.openProductionOrders().isEmpty() && controller.openRequests().isEmpty()
                && crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE
                && crane.tank().isEmpty() && barsPressed == BAR_MINIMUM;
    }

    // --- act (d): no milk ------------------------------------------------------------------------------------------------

    private void milkChapter(VisualScript script) {
        script.server(TAG + "empty the milk bay (declared: the milk leaves the world)", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    int inBay = bay(level, dock, MILK_BAY).millibuckets();
                    FluidStack drained = bay(level, dock, MILK_BAY).drain(inBay, false);
                    if (drained.getAmount() != inBay || inBay <= 0)
                        throw new VisualTestException("the milk bay gave " + drained.getAmount() + " of " + inBay
                                + " mB");
                    baseMilk -= inBay;
                    LOGGER.info(PREFIX + TAG + "declared: {} mB of milk taken out of the milk bay", inBay);
                    quietWatch = ServerTickWatch.start(NAME, tickServer -> {
                        List<ProductionOrder<ItemKey, RackPosition>> open = controller(tickServer.overworld(), dock)
                                .openProductionOrders();
                        if (!open.isEmpty())
                            throw new VisualTestException("an order was started without milk or tank: " + open);
                    });
                })
                .serverUntil(TAG + "wait until the warehouse counts no milk",
                        (server, context) -> controller(server.overworld(), context.origin()).fluidStockIndex()
                                .count(milk()) == 0L, SYNC_TIMEOUT_TICKS);
        openKeeper(script, "the chocolate row satisfied", context -> satisfied(context, CHOCOLATE_ROW));
        scrollMinimum(script, CHOCOLATE_ROW, RAISED_MINIMUM_MB, FLUID_STEP_MB);
        script.serverUntil(TAG + "the warehouse rule has the raised minimum",
                        (server, context) -> controller(server.overworld(), context.origin()).fluidStockRules()
                                .ruleFor(chocolate()).map(StockRule::minimum).orElse(StockRule.UNSET)
                                == RAISED_MINIMUM_MB, SYNC_TIMEOUT_TICKS)
                .until(TAG + "the chocolate row waits for the milk",
                        context -> waitsForMilk(context), OUTCOME_TIMEOUT_TICKS);
        waitRuleIntervals(script);
        script.server(TAG + "CHECK nothing was ordered for two rule intervals", (server, context) -> {
                    check();
                    quiet();
                    WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
                    if (controller.fluidRestockOutcomeOf(chocolate()) != RestockOutcome.WAITING_FOR_FLUID
                            || !controller.fluidRestockMissing(chocolate()).equals(Optional.of(
                                    ItemKey.of(Items.MILK_BUCKET))))
                        throw new VisualTestException("the chocolate row reads "
                                + controller.fluidRestockOutcomeOf(chocolate()) + " missing "
                                + controller.fluidRestockMissing(chocolate()));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the chocolate row waits for the milk and ordered nothing "
                            + "for {} ticks", 2 * WareworksConfig.stockRuleIntervalTicks());
                });
        milkShot(script, "fluidrestock-keeper-milk", "en_us");
        language.switchTo(script, TAG, "de_de");
        milkShot(script, "fluidrestock-keeper-milk-de", "de_de");
        language.switchTo(script, TAG, "es_es");
        milkShot(script, "fluidrestock-keeper-milk-es", "es_es");
        language.switchTo(script, TAG, "en_us");
        closeScreen(script);
    }

    private static boolean waitsForMilk(VisualContext context) {
        return context.minecraft().screen instanceof WarehouseStockKeeperScreen screen
                && screen.state().row(CHOCOLATE_ROW).filter(view -> view.restock() == RestockOutcome.WAITING_FOR_FLUID
                        && view.missingIngredient().equals(Optional.of(ItemKey.of(Items.MILK_BUCKET)))).isPresent();
    }

    private void milkShot(VisualScript script, String label, String code) {
        script.until(TAG + "the keeper screen shows the row waiting for milk (" + code + ")",
                        FluidRestockVisualScenario::waitsForMilk, OUTCOME_TIMEOUT_TICKS)
                .client(TAG + "rest the cursor on the chocolate row", context -> ScreenInput.hover(context.minecraft(),
                        ScreenInput.keeperItemCell(keeperScreen(context), CHOCOLATE_ROW)))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the chocolate row's tooltip names the milk (" + code + ")", context -> {
                    List<String> tooltip = keeperTooltip(context, CHOCOLATE_ROW);
                    String line = restockLine(RestockOutcome.WAITING_FOR_FLUID);
                    String missing = missingLine(milk());
                    if (code.equals("en_us")) {
                        englishMilkLine = line;
                        englishMilkMissing = missing;
                    } else {
                        requireTranslated(line, englishMilkLine, code);
                        requireTranslated(missing, englishMilkMissing, code);
                    }
                    requireLine(tooltip, line);
                    requireLine(tooltip, missing);
                    String bucketName = new ItemStack(Items.MILK_BUCKET).getHoverName().getString();
                    if (tooltip.stream().anyMatch(shown -> shown.contains(bucketName)))
                        throw new VisualTestException("the tooltip names the bucket '" + bucketName + "': " + tooltip);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the chocolate row's tooltip in {}: {}", code, tooltip);
                })
                .shot(label);
    }

    // --- act (e): no tank crane ------------------------------------------------------------------------------------------

    private void tankChapter(VisualScript script) {
        closeScreen(script);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WRENCH, "the wrench",
                stack -> stack.is(AllItems.WRENCH.get()));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, new ArmVisualScenario.Click("the dock with the wrench", BlockPos.ZERO,
                Direction.UP, DOCK_STRIP, DOCK_CLICK_EYE));
        script.serverUntil(TAG + "wait until the dock has no tank",
                        (server, context) -> !crane(server.overworld(), context.origin()).hasTank(), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the wrench took the empty tank out", (server, context) -> {
                    check();
                    quiet();
                    ServerPlayer player = context.serverPlayer(server);
                    int tanks = 0;
                    boolean keepsFluid = false;
                    for (ItemStack stack : player.getInventory().items)
                        if (stack.is(WareworksItems.CRANE_FLUID_TANK.get())) {
                            tanks += stack.getCount();
                            keepsFluid |= CraneFluidTankItem.content(stack).isPresent();
                        }
                    StackerCraneBlockEntity crane = crane(server.overworld(), context.origin());
                    if (tanks != 1 || keepsFluid || !crane.isControllerLinked())
                        throw new VisualTestException("the take-out gave " + tanks + " tank(s), keeping fluid "
                                + keepsFluid + "; the dock is linked " + crane.isControllerLinked());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real wrench click took the empty Crane Fluid Tank out; the "
                            + "aisle has no tank crane");
                });
        openKeeper(script, "the chocolate row without a tank crane",
                context -> outcome(context, CHOCOLATE_ROW) == RestockOutcome.NO_TANK_CRANE);
        waitRuleIntervals(script);
        script.server(TAG + "CHECK nothing was ordered without a tank crane", (server, context) -> {
                    check();
                    quiet();
                    WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
                    if (controller.fluidRestockOutcomeOf(chocolate()) != RestockOutcome.NO_TANK_CRANE)
                        throw new VisualTestException("the chocolate row reads "
                                + controller.fluidRestockOutcomeOf(chocolate()));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the chocolate row reads NO_TANK_CRANE and ordered nothing "
                            + "for {} ticks", 2 * WareworksConfig.stockRuleIntervalTicks());
                });
        noTankShot(script, "fluidrestock-keeper-notank", "en_us");
        language.switchTo(script, TAG, "de_de");
        noTankShot(script, "fluidrestock-keeper-notank-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        closeScreen(script);
        // The ledger runs through the take-out: a tank that kept fluid, or fluid lost from the crane, breaks it.
        script.server(TAG + "stop the per-tick ledger and prove it", this::finishLedger);
        script.server(TAG + "stop the quiet watch", (server, context) -> {
            ServerTickWatch running = quietWatch;
            if (running == null)
                throw new VisualTestException("the quiet watch is not running");
            running.check();
            running.stop();
            quietWatch = null;
            LOGGER.info(PREFIX + TAG + "CHECK PASS no production order for {} ticks without milk, then without a tank "
                    + "crane", running.ticks());
        });
    }

    /** Two whole rule intervals of server ticks, the interval read from the server config at run time. */
    private static void waitRuleIntervals(VisualScript script) {
        long[] until = {0L};
        script.server(TAG + "start two rule intervals", (server, context) -> until[0] = server.overworld()
                        .getGameTime() + 2L * WareworksConfig.stockRuleIntervalTicks() + SETTLE_TICKS)
                .serverUntil(TAG + "two rule intervals have passed",
                        (server, context) -> server.overworld().getGameTime() >= until[0], OUTCOME_TIMEOUT_TICKS);
    }

    private void noTankShot(VisualScript script, String label, String code) {
        script.until(TAG + "the keeper screen shows the row without a tank crane (" + code + ")",
                        context -> context.minecraft().screen instanceof WarehouseStockKeeperScreen
                                && outcome(context, CHOCOLATE_ROW) == RestockOutcome.NO_TANK_CRANE,
                        OUTCOME_TIMEOUT_TICKS)
                .client(TAG + "rest the cursor on the chocolate row", context -> ScreenInput.hover(context.minecraft(),
                        ScreenInput.keeperItemCell(keeperScreen(context), CHOCOLATE_ROW)))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the chocolate row's tooltip says it needs a tank crane (" + code + ")",
                        context -> {
                            List<String> tooltip = keeperTooltip(context, CHOCOLATE_ROW);
                            String line = restockLine(RestockOutcome.NO_TANK_CRANE);
                            if (code.equals("en_us"))
                                englishNoTankLine = line;
                            else
                                requireTranslated(line, englishNoTankLine, code);
                            requireLine(tooltip, line);
                            LOGGER.info(PREFIX + TAG + "CHECK PASS the chocolate row's tooltip in {}: {}", code,
                                    tooltip);
                        })
                .shot(label);
    }

    // --- the per-tick watch: ledger, rules and frozen moments ----------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        for (int slot : new int[] {HOTBAR_CHOCOLATE, HOTBAR_BAR})
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        baseItems = withPlayerTanks(server, items(level, dock));
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, baseItems);
        baseSugar = baseItems.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        baseCocoa = baseItems.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        baseMilk = fluid.getOrDefault(milk(), 0L);
        baseChocolate = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        if (baseMilk != MILK_MB || baseChocolate != 0L || baseItems.getOrDefault(bar(), 0L) != 0L)
            throw new VisualTestException("the baseline is not the built scene: " + SceneItemCensus.describe(baseItems)
                    + " / " + SceneFluidCensus.describe(fluid));
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {}", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Every server tick: the rejoin check, the job rules, the orders against the keeper's rows, the collects the crane
     * lands, the item and fluid ledger, the fluid orders against the landings, then the armed moment.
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
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders();
        ServerLevel saved = levelAtSave;
        if (saved != null && saved != level) {
            levelAtSave = null;
            UUID id = firstOrder;
            Optional<ProductionOrder<ItemKey, RackPosition>> found = orders.stream()
                    .filter(candidate -> candidate.id().equals(id)).findFirst();
            long open = orders.stream().filter(ProductionOrder::isOpen).count();
            if (!carriesSavedCollect(crane) || found.isEmpty() || !found.get().isOpen() || !found.get().isRestock()
                    || found.get().produced() != producedAtSave || open != 1)
                throw new VisualTestException("on the first tick after the rejoin the crane holds "
                        + crane.tank().millibuckets() + " mB of " + crane.tank().fluid() + " on " + crane.currentJob()
                        + " (saved: collect " + savedCollect + " with " + savedCollectMb + " mB), the restock order is "
                        + found + ", open orders " + open);
            rejoinChecked = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS on the first tick after the rejoin (game time {}) the crane carries "
                    + "the same {} mB of chocolate on collect {}; the same restock order, flagged, counts {} mB",
                    level.getGameTime(), savedCollectMb, savedCollect, producedAtSave);
        }

        // Orders: only the keeper orders here, each started while its row says it orders, one open per row.
        int openChocolate = 0;
        int openBars = 0;
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            if (!ordersSeen.containsKey(order.id())) {
                ordersSeen.put(order.id(), order.made() + " x" + order.resultAmount());
                RestockOutcome row = order.makesFluid() ? controller.fluidRestockOutcomeOf(chocolate())
                        : controller.restockOutcomeOf(bar());
                if (!order.isRestock() || order.isStep() || !row.isOrdering())
                    throw new VisualTestException("order " + order + " started while its row reads " + row);
                if (order.made().equals(Made.fluid(CHOCOLATE_ID)))
                    chocolateOrders.put(order.id(), (long) order.resultAmount());
                else if (order.made().equals(Made.item(bar())))
                    barOrders.add(order.id());
                else
                    throw new VisualTestException("an order makes " + order.made());
                LOGGER.info(PREFIX + TAG + "restock order {} started: {} x{} (row reads {})", order.id(),
                        order.made(), order.resultAmount(), row);
            }
            if (order.state() == ProductionOrderState.COMPLETE)
                completed.add(order.id());
            if (order.isOpen()) {
                if (order.makesFluid())
                    openChocolate++;
                else
                    openBars++;
            }
        }
        if (openChocolate > 1 || openBars > 1)
            throw new VisualTestException("more than one open restock order for a row: " + orders);

        // Jobs: no FILL; a collect of chocolate lands once it is no longer the job.
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        if (job.filter(running -> running.type() == JobType.FILL).isPresent())
            throw new VisualTestException("a FILL job runs: " + job.get());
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

        // The ledger. A Crane Fluid Tank in the dock is counted by the census; act (e)'s wrench moves it into the
        // player's inventory, so the players' tanks are counted too, with whatever fluid they keep.
        Map<ItemKey, Long> items = withPlayerTanks(server, items(level, dock));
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
        Map<ItemKey, Long> expected = SceneItemCensus.plus(baseItems, ItemKey.of(Items.SUGAR), -usedSugar);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.COCOA_BEANS), -usedSugar);
        expected = SceneItemCensus.plus(expected, bar(), bars);
        if (!items.equals(expected))
            throw new VisualTestException("items changed beyond the recipes and bars: "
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
            throw new VisualTestException("chocolate does not add up: the scene holds " + chocolateNow + " mB after "
                    + recipes + " recipes made " + made + " mB and " + bars + " bars were pressed");

        // Fluid orders: never above their amount, never falling, never above what the crane landed.
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            if (!order.makesFluid())
                continue;
            if (order.produced() > order.resultAmount())
                throw new VisualTestException("the fluid order " + order.id() + " counts " + order.produced()
                        + " mB of " + order.resultAmount());
            Long before = producedSeen.get(order.id());
            if (before != null && order.produced() < before)
                throw new VisualTestException("the fluid order " + order.id() + " fell from " + before + " to "
                        + order.produced() + " mB");
            producedSeen.put(order.id(), order.produced());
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
            case BARS_POUR -> job.filter(running -> running.type() == JobType.POUR
                    && running.target().equals(PRESS_STATION)).isPresent() && phase == CranePhase.DROP
                    && inPhase >= Math.max(1, WareworksConfig.transferTicks() / 2);
            case NONE -> false;
        };
    }

    private boolean carriesSavedCollect(StackerCraneBlockEntity crane) {
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.id().equals(savedCollect)).isPresent() && crane.tank().millibuckets() == savedCollectMb
                && crane.tank().fluid().equals(Optional.of(chocolate()));
    }

    /** {@code items} plus every Crane Fluid Tank the players hold, so the take-out moves a tank and changes nothing. */
    private static Map<ItemKey, Long> withPlayerTanks(MinecraftServer server, Map<ItemKey, Long> items) {
        Map<ItemKey, Long> counted = items;
        for (ServerPlayer player : server.getPlayerList().getPlayers())
            for (ItemStack stack : player.getInventory().items)
                if (stack.is(WareworksItems.CRANE_FLUID_TANK.get()))
                    counted = SceneItemCensus.plus(counted, ItemKey.of(stack), stack.getCount());
        return counted;
    }

    private long producedTotal() {
        long total = 0L;
        for (long produced : producedSeen.values())
            total += produced;
        return total;
    }

    /** {@link FluidRestockSettlement} of the chocolate with the bay at rest holding {@code inBay}. */
    private Optional<String> settlement(int inBay) {
        return FluidRestockSettlement.problem(chocolateOrders, producedSeen, landed, PER_RECIPE_MB, inBay,
                baseChocolate, PER_BAR_MB * barsPressed);
    }

    private void finishLedger(MinecraftServer server, VisualContext context) {
        ServerTickWatch running = watch;
        if (running == null)
            throw new VisualTestException("the per-tick watch is not running");
        running.check();
        running.stop();
        ledgerOn = false;
        watch = null;
        int inBay = bay(server.overworld(), context.origin(), CHOCOLATE_BAY).millibuckets();
        Optional<String> settlement = settlement(inBay);
        if (barsPressed != BAR_MINIMUM || settlement.isPresent() || landed != PER_RECIPE_MB * recipes
                || barOrders.isEmpty() || chocolateOrders.size() != producedSeen.size()
                || !completed.containsAll(ordersSeen.keySet()))
            throw new VisualTestException("the run ends with " + recipes + " recipes, " + barsPressed + " bars, "
                    + landed + " mB landed, " + producedSeen + " produced, orders " + ordersSeen
                    + settlement.map(why -> ": " + why).orElse(""));
        LOGGER.info(PREFIX + TAG + "CHECK PASS over {} server ticks: {} restock orders ({}), {} mixer recipes made {} mB "
                + "of chocolate, the crane landed {} mB from the Fluid Intake, the fluid orders counted exactly what "
                + "they asked ({} mB) and the {} mB of whole runs beyond that are in the bay, {} bars pressed",
                running.ticks(), ordersSeen.size(), ordersSeen.values(), recipes, PER_RECIPE_MB * recipes, landed,
                producedTotal(), landed - producedTotal(), barsPressed);
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
    }

    private void quiet() {
        ServerTickWatch running = quietWatch;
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
                .until(TAG + "the client sees the frozen moment " + moment, FluidRestockVisualScenario::clientFrozen,
                        SYNC_TIMEOUT_TICKS);
    }

    private static boolean clientFrozen(VisualContext context) {
        return context.minecraft().level != null && context.minecraft().level.tickRateManager().isFrozen();
    }

    private Map<ItemKey, Long> items(ServerLevel level, BlockPos dock) {
        return ChocolateHallLayout.items(level, dock, censusBox);
    }

    // --- the keeper's screen ---------------------------------------------------------------------------------------------

    /** Opens the closed keeper screen the way a player does: a real click on the keeper with an empty hand. */
    private static void openKeeper(VisualScript script, String what, java.util.function.Predicate<VisualContext> ready) {
        script.client(TAG + "CHECK no screen is open before the keeper is clicked", context -> {
            if (context.minecraft().screen != null)
                throw new VisualTestException("a screen is still open: " + context.minecraft().screen);
        });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, KEEPER_CLICK);
        script.until(TAG + "the keeper's screen is open and linked",
                        context -> context.minecraft().screen instanceof WarehouseStockKeeperScreen screen
                                && screen.state().linked() && !screen.state().rows().isEmpty(), SCREEN_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
        script.until(TAG + "the keeper's screen shows " + what,
                        context -> context.minecraft().screen instanceof WarehouseStockKeeperScreen && ready.test(
                                context), OUTCOME_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
    }

    private static void closeScreen(VisualScript script) {
        script.client(TAG + "close the screen", context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null && context.minecraft().screen != null)
                        player.closeContainer();
                })
                .until(TAG + "wait until the screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS);
    }

    private static WarehouseStockKeeperScreen keeperScreen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseStockKeeperScreen screen)
            return screen;
        throw new VisualTestException("the stock keeper screen is not open (screen: " + context.minecraft().screen
                + ")");
    }

    private static RestockOutcome outcome(VisualContext context, int row) {
        if (!(context.minecraft().screen instanceof WarehouseStockKeeperScreen screen))
            return RestockOutcome.NOT_GOVERNING;
        return screen.state().row(row).map(StockKeeperScreenState.RowView::restock)
                .orElse(RestockOutcome.NOT_GOVERNING);
    }

    /** A met row: the status says satisfied and the restock part neither orders nor waits. */
    private static boolean satisfied(VisualContext context, int row) {
        if (!(context.minecraft().screen instanceof WarehouseStockKeeperScreen screen))
            return false;
        return screen.state().row(row).filter(view -> view.status() == StockRuleStatus.SATISFIED
                && !view.restock().isBlocked() && !view.restock().isOrdering()).isPresent();
    }

    private static List<String> keeperTooltip(VisualContext context, int row) {
        WarehouseStockKeeperScreen screen = keeperScreen(context);
        return ScreenInput.keeperTooltip(screen, ScreenInput.keeperItemCell(screen, row)).stream()
                .map(Component::getString).toList();
    }

    private static String restockLine(RestockOutcome outcome) {
        return WareworksLang.translateDirect(WareworksLang.keeperRestockKey(outcome)).getString();
    }

    /** The "Missing: ..." line naming a fluid by its own name, never by its bucket (plan P7). */
    private static String missingLine(FluidKey fluid) {
        return WareworksLang.translateDirect(WareworksLang.KEEPER_MISSING_INGREDIENT,
                fluid.toStack(BucketFormat.BUCKET).getHoverName()).getString();
    }

    private static void requireLine(List<String> tooltip, String line) {
        if (!tooltip.contains(line))
            throw new VisualTestException("the keeper's tooltip " + tooltip + " lacks '" + line + "'");
    }

    private static void requireTranslated(String line, String english, String code) {
        if (english.isEmpty() || line.equals(english))
            throw new VisualTestException("'" + line + "' in " + code + " is no translation of '" + english + "'");
    }

    private static void hoverTitle(VisualContext context) {
        WarehouseStockKeeperScreen screen = keeperScreen(context);
        ScreenInput.hover(context.minecraft(), new ScreenInput.Point(screen.getGuiLeft() + 12, screen.getGuiTop() + 4));
    }

    // --- build and state (server thread) ---------------------------------------------------------------------------------

    private static void fitTank(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server.overworld(), context.origin());
        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        if (!crane.hasTank())
            throw new VisualTestException("the crane took no tank");
    }

    /**
     * The chocolate station: 4 sugar, 4 cocoa beans and 1000 mB of milk -> 1000 mB of chocolate (the result last, so
     * the pattern appears whole); the press: 250 mB of chocolate -> 1 Bar of Chocolate. Written in one step, so no
     * restock pass sees one without the other. The pattern screens are fluidresult's subject.
     */
    private static void writePatterns(MinecraftServer server, VisualContext context) {
        requireReady(server, context);
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseProductionBlockEntity press = station(level, dock, PRESS_STATION_REL);
        if (press.editFluidCell(PATTERN_SLOT, 0, CHOCOLATE_ID, PER_BAR_MB)
                != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || !press.setPatternEntry(PATTERN_SLOT, ProductionPatterns.RESULT_ENTRY, bar(), 1))
            throw new VisualTestException("the press station refused its pattern");
        WarehouseProductionBlockEntity station = maker(level, dock);
        if (!station.setPatternEntry(PATTERN_SLOT, 0, ItemKey.of(Items.SUGAR), PER_RUN_ITEMS)
                || !station.setPatternEntry(PATTERN_SLOT, 1, ItemKey.of(Items.COCOA_BEANS), PER_RUN_ITEMS)
                || station.editFluidCell(PATTERN_SLOT, 0, milkId(), RUN_MB)
                        != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || station.editFluidResult(PATTERN_SLOT, Optional.of(new FluidCell(CHOCOLATE_ID, RUN_MB)))
                        != WarehouseProductionBlockEntity.EditOutcome.CHANGED)
            throw new VisualTestException("the chocolate station refused its pattern");
        if (station.activePatterns().size() != 1 || press.activePatterns().size() != 1)
            throw new VisualTestException("the stations plan with " + station.activePatterns() + " and "
                    + press.activePatterns());
        LOGGER.info(PREFIX + TAG + "the chocolate station makes {} mB of chocolate per run, the press 1 bar of {} mB",
                RUN_MB, PER_BAR_MB);
    }

    private static void requireReady(MinecraftServer server, VisualContext context) {
        if (controller(server.overworld(), context.origin()).status() != ControllerStatus.READY)
            throw new VisualTestException("the warehouse is not ready");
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
        player.getInventory().setItem(HOTBAR_KEEPER, WareworksBlocks.WAREHOUSE_STOCK_KEEPER.asStack());
        player.getInventory().setItem(HOTBAR_CHOCOLATE, new ItemStack(chocolateBucket()));
        player.getInventory().setItem(HOTBAR_BAR, AllItems.BAR_OF_CHOCOLATE.asStack());
        player.getInventory().setItem(HOTBAR_WRENCH, AllItems.WRENCH.asStack());
        player.getInventory().setItem(HOTBAR_CAKE, AllItems.CREATIVE_BLAZE_CAKE.asStack());
        player.getInventory().selected = HOTBAR_EMPTY;
        player.inventoryMenu.broadcastChanges();
    }

    private static boolean keeperPlaced(ServerLevel level, BlockPos dock) {
        BlockPos pos = layout(dock).rackPos(KEEPER);
        if (!pos.equals(dock.offset(KEEPER_REL)))
            throw new VisualTestException("the keeper's rack is at " + pos + ", the click aims at "
                    + dock.offset(KEEPER_REL));
        if (!(level.getBlockEntity(pos) instanceof WarehouseStockKeeperBlockEntity))
            return false;
        Direction facing = level.getBlockState(pos).getValue(WarehouseStockKeeperBlock.FACING);
        if (facing != Direction.EAST)
            throw new VisualTestException("the click placed the keeper facing " + facing + ", not the aisle");
        return !controller(level, dock).isMembershipDirty();
    }

    private static WarehouseStockKeeperBlockEntity keeper(ServerLevel level, BlockPos dock) {
        WarehouseStockKeeperBlockEntity keeper = WareworksBlockEntityTypes.WAREHOUSE_STOCK_KEEPER.getNullable(level,
                layout(dock).rackPos(KEEPER));
        if (keeper == null)
            throw new VisualTestException("the stock keeper is missing");
        return keeper;
    }

    private ProductionOrder<ItemKey, RackPosition> firstOrder(ServerLevel level, BlockPos dock) {
        UUID id = firstOrder;
        return controller(level, dock).productionOrders().stream().filter(order -> order.id().equals(id)).findFirst()
                .orElseThrow(() -> new VisualTestException("the first chocolate order " + id + " is gone"));
    }
}
