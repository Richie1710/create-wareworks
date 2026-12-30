package dev.wareworks.dev;

import static dev.wareworks.dev.ChocolateHallLayout.AISLE;
import static dev.wareworks.dev.ChocolateHallLayout.BASIN;
import static dev.wareworks.dev.ChocolateHallLayout.BURNER;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_BAY;
import static dev.wareworks.dev.ChocolateHallLayout.CHOCOLATE_ID;
import static dev.wareworks.dev.ChocolateHallLayout.DRAIN;
import static dev.wareworks.dev.ChocolateHallLayout.EMPTY_BUCKETS;
import static dev.wareworks.dev.ChocolateHallLayout.INTAKE_C;
import static dev.wareworks.dev.ChocolateHallLayout.INTAKE_C_REL;
import static dev.wareworks.dev.ChocolateHallLayout.MAKER_REL;
import static dev.wareworks.dev.ChocolateHallLayout.MILK_MB;
import static dev.wareworks.dev.ChocolateHallLayout.MIXER;
import static dev.wareworks.dev.ChocolateHallLayout.PER_RECIPE_MB;
import static dev.wareworks.dev.ChocolateHallLayout.STOCK_ITEMS;
import static dev.wareworks.dev.ChocolateHallLayout.bay;
import static dev.wareworks.dev.ChocolateHallLayout.bucket;
import static dev.wareworks.dev.ChocolateHallLayout.burner;
import static dev.wareworks.dev.ChocolateHallLayout.chocolate;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucket;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucketKey;
import static dev.wareworks.dev.ChocolateHallLayout.clientMaker;
import static dev.wareworks.dev.ChocolateHallLayout.controller;
import static dev.wareworks.dev.ChocolateHallLayout.crane;
import static dev.wareworks.dev.ChocolateHallLayout.heat;
import static dev.wareworks.dev.ChocolateHallLayout.intake;
import static dev.wareworks.dev.ChocolateHallLayout.inward;
import static dev.wareworks.dev.ChocolateHallLayout.layout;
import static dev.wareworks.dev.ChocolateHallLayout.maker;
import static dev.wareworks.dev.ChocolateHallLayout.milk;
import static dev.wareworks.dev.ChocolateHallLayout.milkId;
import static dev.wareworks.dev.ChocolateHallLayout.overflowChocolate;
import static dev.wareworks.dev.ChocolateHallLayout.terminal;
import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;

import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.RequestRejection;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.content.selector.SelectorTexts;
import dev.wareworks.content.station.ProductionMenuLayout;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.TerminalFluids;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.terminal.FluidQuestion;
import dev.wareworks.core.terminal.FluidRowState;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.Minecraft;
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "selectorfluid" (issue #91, ADR-099): a <b>Recipe Selector station that makes a fluid</b>. The chocolate
 * hall of {@code fluidresult} ({@link ChocolateHallLayout}, unchanged) with a Recipe Selector on the Basin under the
 * Mechanical Mixer: one pattern makes 250 mB of chocolate from 1 sugar, 1 cocoa beans and 250 mB of milk (one run of
 * Create's {@code mixing/chocolate}), a second one makes Andesite Alloy ({@code mixing/andesite_alloy}, which needs no
 * heat and runs on the heated Basin). The chocolate leaves the Basin by its spout into the Item Drain and a pump into
 * Fluid Intake C, the station's fluid return; the alloy leaves by the same spout into the Item Drain, which carries an
 * item that holds no fluid on in the direction it came (south) and hands it to a pulling andesite belt funnel on top of
 * it ({@code DirectBeltInputBehaviour#tryExportingToBeltFunnel} looks above the drain), which inserts it into a new
 * Warehouse Input at rack (2, level 1, RIGHT) behind the funnel, the station's item return input. The rack positions
 * (3, 0, RIGHT) and (4, 0, RIGHT) the plan named are the hall's drain and burner, so the input stands above Intake C.
 * <p>
 * Every step a player takes is a real one ({@link RealClicks}, {@link ScreenInput}, {@link TerminalOrder}):
 * <ol>
 *   <li>the Recipe Selector linked to the station, placed on the Basin's north face and the item return input bound,
 *       all with sneak-clicks; an Ender Recipe Selector is refused on Intake C ({@code binding-refused});</li>
 *   <li>both patterns written in the station's screen; the chocolate slot is drawn red with the "bind a Fluid Intake"
 *       line while the station has no fluid return ({@code pattern-no-return});</li>
 *   <li>the terminal shows the chocolate at 0 mB in state {@link FluidRowState#NO_FLUID_RETURN}; its tooltip says why
 *       and a click on it is refused with {@link RequestRejection#NO_FLUID_RETURN}, no order made
 *       ({@code no-fluid-return});</li>
 *   <li>Intake C bound with a sneak-click; the chocolate cell is {@link FluidRowState#MAKEABLE} and the red line is gone;
 *       three orders back to back at the terminal: one bucket of chocolate (its make question accepted by a click), one
 *       Andesite Alloy, one bucket of chocolate again;</li>
 *   <li>frozen: the Mixer making chocolate with the Basin's filter on the chocolate bucket ({@code mixing}), the crane
 *       collecting at Intake C ({@code collect}); the station's goggles with the fluid return line and the line named by
 *       its fluid in English, German and Spanish;</li>
 *   <li>a save, quit and rejoin while the crane carries collected chocolate: on the first tick of the new server the
 *       same collect with the same millibuckets, the order credited with nothing more ({@code rejoined});</li>
 *   <li>the Basin on the alloy line after the switch ({@code alloy}), then all three orders complete ({@code done}).</li>
 * </ol>
 * On <b>every server tick</b> ({@link ServerTickWatch}, from the baseline to the end, across the rejoin): the milk in the
 * scene plus 250 mB per chocolate recipe is the milk of the start, the chocolate in the scene is 250 mB per recipe;
 * the items differ from the start only by the recipes (sugar and cocoa beans used one for one, andesite and iron nuggets
 * one for one into alloy) and the buckets filled; every bound fluid order returns through Intake C and its
 * {@code Produced} never exceeds what the crane landed from there; the Basin's filter changes only after a tick in which
 * the Basin was idle ({@link SelectorMachine#idle()}) with both tanks empty, and leaves a line only once that line's
 * order is complete; no selector hold, no timed-out order, no production order before Intake C is bound, and a
 * {@code FILL} job starts only once the chocolate bay holds all it fills (the terminal's fluid orders fill buckets, so
 * there are {@code FILL} jobs; none fills chocolate before it is in a bay).
 * <p>
 * Grep {@code selectorfluid: ALL CHECKS PASSED in English and German} and {@code [WareworksVisual] PASSED: 14 shots}
 * (21 {@code selectorfluid: CHECK PASS} lines); about 2.5 minutes including Gradle. Its three
 * {@code Saving and pausing game...} lines come from the three language switches (German, Spanish, back to English).
 */
public final class SelectorFluidVisualScenario implements VisualScenario {
    public static final String NAME = "selectorfluid";

    private static final String WORLD_FOLDER = "wareworks_visual_selectorfluid";
    private static final String TAG = NAME + ": ";

    /** The item return input: above Intake C, behind the belt funnel on the drain. */
    static final RackPosition INPUT_R = RackPosition.of(2, 1, Side.RIGHT);
    static final BlockPos INPUT_R_REL = new BlockPos(1, 1, -2);
    /** On top of the Item Drain, facing north: it takes what leaves the drain southwards into the input behind it. */
    static final BlockPos RETURN_FUNNEL = new BlockPos(1, 1, -3);
    /** Where the sneak-click on the Basin's north face puts the selector. */
    static final BlockPos SELECTOR_REL = new BlockPos(1, 1, -5);
    static final RackPosition ALLOY_STORE = RackPosition.of(3, 0, Side.LEFT);

    private static final int BUCKET_MB = 1000;
    private static final int RUN_MB = PER_RECIPE_MB;
    private static final int ALLOY_STOCK = 16;
    private static final int CHOCOLATE_ORDERS = 2;
    private static final int RESULT_STEP_MB = 50;
    private static final double RAIL_TOP = dev.wareworks.content.crane.WarehouseRailBlock.HEIGHT_PIXELS / 16.0;

    private static final int HOTBAR_SUGAR = 0;
    private static final int HOTBAR_COCOA = 1;
    private static final int HOTBAR_MILK = 2;
    private static final int HOTBAR_CHOCOLATE = 3;
    private static final int HOTBAR_ANDESITE = 4;
    private static final int HOTBAR_NUGGET = 5;
    private static final int HOTBAR_ALLOY = 6;
    private static final int HOTBAR_SELECTORS = 7;
    /** The creative blaze cake first, then the Ender Recipe Selector. */
    private static final int HOTBAR_EIGHT = 8;
    private static final int CHOCOLATE_SLOT = 0;
    private static final int ALLOY_SLOT = 1;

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
    private static final int MIXER_DOWN_TICKS = 15;
    private static final long RUN_TIMEOUT_MILLIS = 20L * 60L * 1000L;

    private static final CameraView HALL = CameraView.of("hall", 7.5, 6.5, 3.5, 0.5, 0.5, -5.0);
    private static final CameraView AT_MAKER = CameraView.of("maker", -0.8, 3.6, -4.5, 1.2, 2.5, -4.5);
    private static final CameraView AT_TERMINAL = CameraView.of("terminal", 0.5, 2.3, -4.6, -0.5, 0.6, -5.5);
    private static final CameraView MIXER_VIEW = CameraView.of("mixer", 7.0, 4.0, -1.5, 2.0, 1.5, -4.0);
    private static final CameraView COLLECT_VIEW = CameraView.of("collect", 0.5, 3.2, 1.8, 0.5, 0.8, -3.0);
    /** From above the pump's cog, at the station's top face (the pump covers its back face), as in fluidresult. */
    private static final CameraView MAKER_GOGGLES = CameraView.of("goggles-maker", 2.6, 4.6, -6.6, 1.5, 3.0, -5.5);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, MIXING, COLLECT, ALLOY
    }

    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    private volatile boolean intakeBound;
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
    private long baseAndesite;
    private long baseNuggets;
    private long baseMilk;
    private volatile long recipes;
    private volatile long alloys;
    private volatile long filledBuckets;
    private final Map<UUID, Integer> collecting = new HashMap<>();
    private volatile long landed;
    private final Map<UUID, Long> producedSeen = new HashMap<>();
    private final Set<UUID> fillsSeen = new HashSet<>();
    /** The last state seen of every order: a finished order leaves the controller's list after a while. */
    private final Map<UUID, ProductionOrderState> statesSeen = new HashMap<>();

    // The Basin's filter, as the last tick left it (server thread).
    private Item filterSeen = Items.AIR;
    private boolean idleBefore;
    private boolean tanksEmptyBefore;
    private final List<Item> switches = new ArrayList<>();

    // The three orders (server thread).
    @Nullable
    private volatile UUID chocolateFirst;
    @Nullable
    private volatile UUID alloyOrder;
    @Nullable
    private volatile UUID chocolateSecond;

    // The collect the save happens during.
    @Nullable
    private volatile UUID savedCollect;
    private volatile int savedCollectMb;
    private volatile long producedAtSave;
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "selectorfluid run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the chocolate hall", ChocolateHallLayout::build)
                .server(TAG + "add the item return input, its belt funnel on the drain and the alloy stock",
                        (server, context) -> buildItemReturn(server, context, false))
                .serverUntil(TAG + "wait until the warehouse knows every member and its stock",
                        SelectorFluidVisualScenario::ready, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit the crane's tank", SelectorFluidVisualScenario::configure)
                .server(TAG + "the player flies, wears goggles and holds the pattern items, the selectors and a cake",
                        SelectorFluidVisualScenario::equipPlayer);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EIGHT, "the creative blaze cake",
                stack -> stack.is(AllItems.CREATIVE_BLAZE_CAKE.get()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the Blaze Burner with the creative blaze cake", BURNER,
                Direction.WEST, new Vec3(-0.55, 1.8, 0.0)));
        script.serverUntil(TAG + "wait until the burner is creative and kindled",
                        (server, context) -> heat(server.overworld(), context.origin()) == HeatLevel.KINDLED,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "the burner is creative; the Ender Recipe Selector takes the cake's slot",
                        (server, context) -> {
                            if (!burner(server.overworld(), context.origin()).isCreative())
                                throw new VisualTestException("the burner is kindled but not creative");
                            ServerPlayer player = context.serverPlayer(server);
                            player.getInventory().setItem(HOTBAR_EIGHT, WareworksBlocks.ENDER_RECIPE_SELECTOR.asStack());
                            player.inventoryMenu.broadcastChanges();
                        });
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(HALL, NAME);
        if (pass != VisualPass.FLYWHEEL)
            return;
        selectorChapter(script);
        patternChapter(script);
        noReturnChapter(script);
        orderChapter(script);
        makingChapter(script);
        alloyChapter(script);
        script.server(TAG + "stop the ledger and prove the orders", this::finishLedger)
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English "
                        + "and German (a Recipe Selector station making chocolate and andesite alloy on one Basin: "
                        + "placed and bound with real clicks, the Ender item refused on the intake, no fluid ordered "
                        + "before the Fluid Intake was bound, two chocolate orders collected from the bound intake and "
                        + "credited once across a save and rejoin, the line switched chocolate -> alloy -> chocolate "
                        + "only on an idle, empty Basin, Spanish goggles too, item and fluid ledger exact on every "
                        + "tick)"));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT, "recipes=%d alloys=%d filled=%d landed=%d "
                + "switches=%s moment=%s", recipes, alloys, filledBuckets, landed, switches.size(), reached));
        var level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
            status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                    .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                            + crane.tank().millibuckets() : "none");
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- chapter 1: the selector placed, the item return input bound, the Ender item refused ---------------------------

    private void selectorChapter(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RequesterVisualScenario.selectHotbar(script, HOTBAR_SELECTORS, "the Recipe Selectors",
                stack -> stack.is(WareworksBlocks.RECIPE_SELECTOR.asItem()));
        RealClicks.sneakClick(script, NAME, "the chocolate station", MAKER_REL, Direction.WEST,
                new Vec3(0.0, 0.5, 0.5), new Vec3(0.5, RAIL_TOP, MAKER_REL.getZ() + 0.5));
        RequesterVisualScenario.actionBar(script, "the link to the chocolate station",
                context -> message(context, WareworksLang.SELECTOR_LINKED_STATION, MAKER_REL));
        RealClicks.sneakClick(script, NAME, "the Basin's north face", BASIN, Direction.NORTH, new Vec3(0.5, 0.6, 0.0),
                new Vec3(0.5, RAIL_TOP, BASIN.getZ() - 1.6));
        RequesterVisualScenario.actionBar(script, "the selector placed",
                context -> message(context, WareworksLang.SELECTOR_PLACED, MAKER_REL));
        RealClicks.sneakClick(script, NAME, "the item return input", INPUT_R_REL, Direction.WEST,
                new Vec3(0.0, 0.5, 0.5), new Vec3(0.5, RAIL_TOP, INPUT_R_REL.getZ() + 0.5));
        RequesterVisualScenario.actionBar(script, "the item return input bound",
                context -> message(context, WareworksLang.SELECTOR_BOUND_RETURN_INPUT, MAKER_REL));
        script.server(TAG + "CHECK the selector stands on the Basin and the item return input is bound",
                (server, context) -> {
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    WarehouseProductionBlockEntity station = maker(level, dock);
                    RecipeSelectorBlockEntity selector = selector(level, dock);
                    if (!selector.machinePos().equals(dock.offset(BASIN)) || station.selectorMode() != SelectorMode.LOCAL
                            || !station.selectorReturnInput().equals(Optional.of(dock.offset(INPUT_R_REL)))
                            || station.selectorFluidReturn().isPresent())
                        throw new VisualTestException("the selector faces " + selector.machinePos() + ", the station "
                                + "is " + station.selectorMode() + " returning items through "
                                + station.selectorReturnInput() + " and fluid through " + station.selectorFluidReturn());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS sneak-clicks linked the selector, placed it on the Basin "
                            + "(kind {}) and bound the item return input; no fluid return yet",
                            station.selectorMachineKind());
                });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EIGHT, "the Ender Recipe Selector",
                stack -> stack.is(WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem()));
        sneakOnIntake(script, "Intake C with the Ender Recipe Selector");
        RequesterVisualScenario.actionBar(script, "the Ender item refused on Intake C",
                context -> WareworksLang.translateDirect(WareworksLang.SELECTOR_REFUSED_ENDER_INTAKE));
        script.server(TAG + "CHECK the Ender item bound nothing", (server, context) -> {
                    WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
                    if (station.selectorFluidReturn().isPresent() || station.selectorMode() != SelectorMode.LOCAL)
                        throw new VisualTestException("the Ender item left the station " + station.selectorMode()
                                + " with the fluid return " + station.selectorFluidReturn());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS an Ender Recipe Selector is refused on a Fluid Intake "
                            + "(packages carry no fluid) and binds nothing");
                })
                .shotWithGui("selectorfluid-binding-refused");
        GoggleShots.reach(script, NAME, 0.0);
    }

    private static void sneakOnIntake(VisualScript script, String what) {
        RealClicks.sneakClick(script, NAME, what, INTAKE_C_REL, Direction.WEST, new Vec3(0.0, 0.6, 0.5),
                new Vec3(0.5, RAIL_TOP, INTAKE_C_REL.getZ() + 1.4));
    }

    /** A selector message naming the block at {@code relative} the way the selector's messages do: "x, y, z". */
    private static Component message(VisualContext context, String key, BlockPos relative) {
        BlockPos pos = context.origin().offset(relative);
        return WareworksLang.translateDirect(key, Component.literal(pos.getX() + ", " + pos.getY() + ", "
                + pos.getZ()));
    }

    // --- chapter 2: both patterns written in the station's screen -------------------------------------------------------

    private void patternChapter(VisualScript script) {
        openMaker(script);
        FeederVisualScenario.patternEntry(script, CHOCOLATE_SLOT, HOTBAR_SUGAR, Items.SUGAR, 0);
        FeederVisualScenario.patternEntry(script, CHOCOLATE_SLOT, HOTBAR_COCOA, Items.COCOA_BEANS, 1);
        milkEntry(script);
        scrollFluid(script, RUN_MB);
        resultEntry(script);
        scrollResult(script, RUN_MB);
        script.client(TAG + "select the second pattern slot with a click on its tab",
                        context -> ScreenInput.click(context.minecraft(),
                                ScreenInput.productionTab(productionScreen(context), ALLOY_SLOT)))
                .until(TAG + "the second slot is selected",
                        context -> productionScreen(context).selectedPattern() == ALLOY_SLOT, SCREEN_TIMEOUT_TICKS);
        FeederVisualScenario.patternEntry(script, ALLOY_SLOT, HOTBAR_ANDESITE, Items.ANDESITE, 0);
        FeederVisualScenario.patternEntry(script, ALLOY_SLOT, HOTBAR_NUGGET, Items.IRON_NUGGET, 1);
        carriedClick(script, HOTBAR_ALLOY, AllItems.ANDESITE_ALLOY::get, "andesite alloy", "the alloy slot's result cell",
                screen -> ScreenInput.productionCell(screen, ProductionMenuLayout.RESULT_CELL),
                screen -> screen.state().entry(ALLOY_SLOT, ProductionMenuLayout.RESULT_CELL)
                        .filter(entry -> entry.key().equals(alloy())).isPresent());
        script.client(TAG + "CHECK both patterns on the client", context -> {
                    ProductionScreenState state = productionScreen(context).state();
                    Optional<FluidCell> milk = state.fluid(CHOCOLATE_SLOT, 0);
                    Optional<FluidCell> made = state.fluidResult(CHOCOLATE_SLOT);
                    if (!entryIs(state, CHOCOLATE_SLOT, 0, Items.SUGAR)
                            || !entryIs(state, CHOCOLATE_SLOT, 1, Items.COCOA_BEANS) || milk.isEmpty()
                            || !milk.get().equals(new FluidCell(milkId(), RUN_MB))
                            || !made.equals(Optional.of(new FluidCell(CHOCOLATE_ID, RUN_MB)))
                            || state.result(CHOCOLATE_SLOT).isPresent())
                        throw new VisualTestException("the chocolate pattern reads " + state.entry(CHOCOLATE_SLOT, 0)
                                + ", " + state.entry(CHOCOLATE_SLOT, 1) + ", " + milk + " -> " + made);
                    if (!entryIs(state, ALLOY_SLOT, 0, Items.ANDESITE) || !entryIs(state, ALLOY_SLOT, 1,
                            Items.IRON_NUGGET) || !entryIs(state, ALLOY_SLOT, ProductionMenuLayout.RESULT_CELL,
                            AllItems.ANDESITE_ALLOY.get()))
                        throw new VisualTestException("the alloy pattern reads " + state.entry(ALLOY_SLOT, 0) + ", "
                                + state.entry(ALLOY_SLOT, 1) + " -> " + state.entry(ALLOY_SLOT,
                                ProductionMenuLayout.RESULT_CELL));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the patterns read 1 sugar, 1 cocoa beans, {} -> {} and "
                            + "1 andesite, 1 iron nugget -> 1 andesite alloy", milk.get(), made.get());
                })
                .client(TAG + "park the mouse", SelectorFluidVisualScenario::parkProductionMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("selectorfluid-pattern")
                .until(TAG + "the screen draws the chocolate slot red for want of a fluid return", context -> {
                    WarehouseProductionScreen screen = productionScreen(context);
                    return screen.state().selector().fluidPatternsWithoutReturn().contains(CHOCOLATE_SLOT)
                            && screen.isRed(CHOCOLATE_SLOT) && !screen.isRed(ALLOY_SLOT);
                }, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "rest the mouse on the chocolate slot's tab", context -> ScreenInput.hover(
                        context.minecraft(), ScreenInput.productionTab(productionScreen(context), CHOCOLATE_SLOT)))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the red line under the chocolate slot", context -> {
                    WarehouseProductionScreen screen = productionScreen(context);
                    List<String> tooltip = strings(ScreenInput.productionTooltip(screen,
                            ScreenInput.productionTab(screen, CHOCOLATE_SLOT)));
                    String line = WareworksLang.translateDirect(WareworksLang.PRODUCTION_SELECTOR_FLUID_NO_RETURN)
                            .getString();
                    if (!tooltip.contains(line))
                        throw new VisualTestException("the chocolate tab's tooltip is " + tooltip + ", expected '"
                                + line + "'");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS without a fluid return the chocolate slot is red: {}",
                            tooltip);
                })
                .shot("selectorfluid-pattern-no-return");
        closeScreen(script, "the station screen");
        script.server(TAG + "CHECK the selector accepts both patterns", (server, context) -> {
                    WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
                    if (station.selectorCheck(CHOCOLATE_SLOT).orElse(null) != SelectorRecipeCheck.Verdict.VALID
                            || station.selectorCheck(ALLOY_SLOT).orElse(null) != SelectorRecipeCheck.Verdict.VALID)
                        throw new VisualTestException("the selector checks the patterns as "
                                + station.selectorCheck(CHOCOLATE_SLOT) + " and " + station.selectorCheck(ALLOY_SLOT));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the Basin's selector accepts the chocolate pattern (one run "
                            + "of {} mB) and the alloy pattern: both VALID", RUN_MB);
                })
                .server(TAG + "put the pattern items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
    }

    private static boolean entryIs(ProductionScreenState state, int slot, int cell, Item item) {
        return state.entry(slot, cell).filter(entry -> entry.key().equals(ItemKey.of(item)) && entry.count() == 1
                && !entry.filter()).isPresent();
    }

    private static void milkEntry(VisualScript script) {
        carriedClick(script, HOTBAR_MILK, () -> Items.MILK_BUCKET, "milk bucket", "fluid cell 0",
                screen -> ScreenInput.productionFluidCell(screen, 0),
                screen -> screen.state().fluid(CHOCOLATE_SLOT, 0).filter(cell -> cell.fluid().equals(milkId()))
                        .isPresent());
    }

    private static void resultEntry(VisualScript script) {
        carriedClick(script, HOTBAR_CHOCOLATE, ChocolateHallLayout::chocolateBucket, "chocolate bucket",
                "the result cell",
                ScreenInput::productionResultCell,
                screen -> screen.state().fluidResult(CHOCOLATE_SLOT).filter(cell -> cell.fluid().equals(CHOCOLATE_ID))
                        .isPresent());
    }

    /** Picks {@code item} up, clicks it onto a cell and puts it back: the cell is a ghost, nothing is taken. */
    private static void carriedClick(VisualScript script, int hotbar, java.util.function.Supplier<Item> held, String item,
            String cell,
            java.util.function.Function<WarehouseProductionScreen, ScreenInput.Point> where,
            Predicate<WarehouseProductionScreen> written) {
        script.client(TAG + "pick up the " + item, context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), hotbar)))
                .until(TAG + "the " + item + " hangs on the mouse",
                        context -> productionScreen(context).getMenu().getCarried().is(held.get()), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "click " + cell + " with the " + item, context -> ScreenInput.click(context.minecraft(),
                        where.apply(productionScreen(context))))
                .until(TAG + "the server wrote " + cell, context -> written.test(productionScreen(context)),
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS)
                .client(TAG + "put the " + item + " back", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.hotbarSlot(productionScreen(context), hotbar)))
                .until(TAG + "the " + item + " is back in its slot",
                        context -> productionScreen(context).getMenu().getCarried().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(CLICK_GAP_TICKS);
    }

    private static void scrollFluid(VisualScript script, int target) {
        int[] scrolledAt = {-1};
        script.until(TAG + "scroll fluid cell 0 to " + target + " mB", context -> {
            WarehouseProductionScreen screen = productionScreen(context);
            int shown = screen.state().fluid(CHOCOLATE_SLOT, 0).map(FluidCell::millibuckets).orElse(0);
            if (shown == target)
                return true;
            if (shown != scrolledAt[0]) {
                scrolledAt[0] = shown;
                ScreenInput.scroll(context.minecraft(), ScreenInput.productionFluidCell(screen, 0),
                        shown < target ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_STEPS * 20);
    }

    private static void scrollResult(VisualScript script, int target) {
        int[] scrolledAt = {-1};
        script.until(TAG + "scroll the fluid result to " + target + " mB", context -> {
            WarehouseProductionScreen screen = productionScreen(context);
            int shown = screen.state().fluidResult(CHOCOLATE_SLOT).map(FluidCell::millibuckets).orElse(0);
            if (shown == target)
                return true;
            if (shown != scrolledAt[0]) {
                scrolledAt[0] = shown;
                ScreenInput.scroll(context.minecraft(), ScreenInput.productionResultCell(screen),
                        shown < target ? 1.0 : -1.0);
            }
            return false;
        }, MAX_SCROLL_STEPS * 20);
    }

    // --- chapter 3: no fluid return, no chocolate order ----------------------------------------------------------------

    private void noReturnChapter(VisualScript script) {
        openTerminal(script, "the chocolate cell without a fluid return",
                screen -> row(screen).filter(found -> found.state() == FluidRowState.NO_FLUID_RETURN).isPresent());
        amount(script, 1);
        script.client(TAG + "rest the mouse on the chocolate cell", context -> ScreenInput.hover(context.minecraft(),
                        chocolateCell(terminalScreen(context))))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "CHECK the chocolate cell at 0 mB says its station has no fluid return", context -> {
                    TerminalFluids.Row found = row(terminalScreen(context)).orElseThrow();
                    String tooltip = String.join(" ", strings(tooltipAtMouse(context, terminalScreen(context))));
                    String reason = WareworksLang.translateDirect(WareworksLang.TERMINAL_FLUID_NO_FLUID_RETURN)
                            .getString();
                    if (found.storedMb() != 0L || !tooltip.contains(reason))
                        throw new VisualTestException("the chocolate cell is " + found + " with the tooltip '" + tooltip
                                + "', expected 0 mB and '" + reason + "'");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the terminal shows the chocolate at 0 mB in state {}: '{}'",
                            found.state(), tooltip);
                })
                .shot("selectorfluid-no-fluid-return")
                .client(TAG + "click the chocolate cell", context -> ScreenInput.click(context.minecraft(),
                        chocolateCell(terminalScreen(context))));
        String[] seen = {"nothing"};
        ArmVisualScenario.untilOrFail(script, TAG + "the terminal refuses the click: no fluid return", context -> {
            WarehouseTerminalScreen screen = terminalScreen(context);
            Optional<Component> line = screen.feedbackLine();
            line.ifPresent(shown -> seen[0] = shown.getString());
            String expected = screen.refusedLine(WareworksLang.translateDirect(RequestRejection.NO_FLUID_RETURN
                    .langKey())).getString();
            return line.filter(shown -> shown.getString().equals(expected)).isPresent();
        }, SCREEN_TIMEOUT_TICKS, context -> "the terminal said '" + seen[0] + "'");
        script.server(TAG + "CHECK the refused click made nothing", (server, context) -> {
            check();
            WarehouseControllerBlockEntity controller = controller(server.overworld(), context.origin());
            if (!controller.productionOrders().isEmpty() || !controller.openRequests().isEmpty())
                throw new VisualTestException("the refused click made " + controller.productionOrders().size()
                        + " production orders and " + controller.openRequests().size() + " requests");
            LOGGER.info(PREFIX + TAG + "CHECK PASS the click was refused with NO_FLUID_RETURN ('{}'): no order, no "
                    + "request", seen[0]);
        });
        closeTerminal(script);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RequesterVisualScenario.selectHotbar(script, HOTBAR_SELECTORS, "the linked Recipe Selector",
                stack -> stack.is(WareworksBlocks.RECIPE_SELECTOR.asItem()));
        sneakOnIntake(script, "Intake C with the Recipe Selector");
        RequesterVisualScenario.actionBar(script, "Intake C bound as the fluid return",
                context -> message(context, WareworksLang.SELECTOR_BOUND_FLUID_RETURN, MAKER_REL));
        script.server(TAG + "CHECK Intake C is the station's fluid return", (server, context) -> {
            check();
            WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
            if (!station.selectorFluidReturn().equals(Optional.of(context.origin().offset(INTAKE_C_REL))))
                throw new VisualTestException("the station returns fluid through " + station.selectorFluidReturn());
            intakeBound = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS a sneak-click bound Intake C as the station's fluid return");
        });
        GoggleShots.reach(script, NAME, 0.0);
        openMaker(script);
        script.until(TAG + "the chocolate slot is no longer red", context -> {
                    WarehouseProductionScreen screen = productionScreen(context);
                    return screen.state().selector().fluidReturn().isPresent()
                            && screen.state().selector().fluidPatternsWithoutReturn().isEmpty()
                            && !screen.isRed(CHOCOLATE_SLOT);
                }, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "CHECK the red line is gone", context -> LOGGER.info(PREFIX + TAG + "CHECK PASS with "
                        + "Intake C bound the chocolate slot is no longer red"));
        closeScreen(script, "the station screen");
    }

    // --- chapter 4: three orders back to back ---------------------------------------------------------------------------

    private void orderChapter(VisualScript script) {
        openTerminal(script, "the chocolate as makeable",
                screen -> row(screen).filter(found -> found.state() == FluidRowState.MAKEABLE).isPresent()
                        && screen.entry(alloy()).isPresent());
        amount(script, 1);
        script.client(TAG + "CHECK the chocolate cell is makeable", context -> {
            TerminalFluids.Row found = row(terminalScreen(context)).orElseThrow();
            if (found.storedMb() != 0L || !found.makeableFluid())
                throw new VisualTestException("the chocolate cell is " + found);
            LOGGER.info(PREFIX + TAG + "CHECK PASS with the fluid return bound the chocolate cell is MAKEABLE: {}",
                    found);
        });
        chocolateOrder(script, 1);
        script.client(TAG + "click the Andesite Alloy cell", context -> TerminalOrder.clickCell(context, NAME,
                alloy()));
        String[] seen = {"nothing"};
        ArmVisualScenario.untilOrFail(script, TAG + "the terminal says the alloy is being produced", context -> {
            Optional<Component> line = terminalScreen(context).feedbackLine();
            line.ifPresent(shown -> seen[0] = shown.getString());
            return line.filter(shown -> TerminalOrder.isProducingSentence(shown.getString(), 1)).isPresent();
        }, SCREEN_TIMEOUT_TICKS, context -> "the terminal said '" + seen[0] + "', not the producing sentence");
        script.serverUntil(TAG + "the alloy order is in", (server, context) -> {
            check();
            Optional<ProductionOrder<ItemKey, RackPosition>> order = controller(server.overworld(), context.origin())
                    .productionOrders().stream().filter(found -> found.itemResult().equals(Optional.of(alloy())))
                    .findFirst();
            order.ifPresent(found -> alloyOrder = found.id());
            return order.isPresent();
        }, SCREEN_TIMEOUT_TICKS);
        chocolateOrder(script, 2);
        script.server(TAG + "CHECK the three orders are bound to their returns", (server, context) -> {
            check();
            ServerLevel level = server.overworld();
            BlockPos dock = context.origin();
            for (UUID id : List.of(chocolateFirst, alloyOrder, chocolateSecond)) {
                ProductionOrder<ItemKey, RackPosition> order = order(level, dock, id);
                RackPosition expected = order.makesFluid() ? INTAKE_C : INPUT_R;
                if (!order.selectorBound() || !order.selectorReturn().equals(Optional.of(expected)))
                    throw new VisualTestException("the order " + order + " is not bound to " + expected);
            }
            LOGGER.info(PREFIX + TAG + "CHECK PASS chocolate, alloy, chocolate ordered back to back: the chocolate "
                    + "orders return through Intake C, the alloy order through the item return input");
        });
        closeTerminal(script);
    }

    /** One bucket of chocolate: a click on its cell, the make question, the offer accepted with a click. */
    private void chocolateOrder(VisualScript script, int which) {
        script.until(TAG + "no question is open before chocolate order " + which,
                        context -> terminalScreen(context).fluidQuestion() == null, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "click the chocolate cell for order " + which, context -> ScreenInput.click(
                        context.minecraft(), chocolateCell(terminalScreen(context))))
                .until(TAG + "the make question is on screen", context -> {
                    FluidQuestion<ItemKey, FluidKey> question = terminalScreen(context).fluidQuestion();
                    return question != null && question.makeFluid().isPresent();
                }, SCREEN_TIMEOUT_TICKS)
                .client(TAG + "CHECK the question makes one bucket", context -> {
                    FluidQuestion<ItemKey, FluidKey> question = terminalScreen(context).fluidQuestion();
                    if (question == null || question.askedMb() != BUCKET_MB
                            || question.makeFluid().get().millibuckets() != BUCKET_MB)
                        throw new VisualTestException("the question for chocolate order " + which + " is " + question);
                })
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "accept the offer with a real click", context -> ScreenInput.click(context.minecraft(),
                        ScreenInput.terminalConfirmButton(terminalScreen(context), true)))
                .serverUntil(TAG + "chocolate order " + which + " is in", (server, context) -> {
                    check();
                    List<ProductionOrder<ItemKey, RackPosition>> fluid = controller(server.overworld(),
                            context.origin()).productionOrders().stream().filter(ProductionOrder::makesFluid).toList();
                    if (fluid.size() < which)
                        return false;
                    ProductionOrder<ItemKey, RackPosition> order = fluid.get(which - 1);
                    if (!order.resultFluid().equals(Optional.of(CHOCOLATE_ID)) || order.resultAmount() != BUCKET_MB)
                        throw new VisualTestException("chocolate order " + which + " is " + order);
                    if (which == 1)
                        chocolateFirst = order.id();
                    else
                        chocolateSecond = order.id();
                    return true;
                }, SCREEN_TIMEOUT_TICKS);
    }

    // --- chapter 5: making it, frozen moments, goggles, a save and rejoin -------------------------------------------

    private void makingChapter(VisualScript script) {
        freezeAt(script, Moment.MIXING, "the Mixer works chocolate in the Basin");
        script.camera(MIXER_VIEW)
                .shot("selectorfluid-mixing")
                .server(TAG + "CHECK the Basin's filter is the chocolate bucket and the selector names the fluid",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            BlockPos dock = context.origin();
                            Item filter = machine(level, dock).currentFilter().getItem();
                            Optional<String> named = selector(level, dock).createSummary().filterFluid();
                            Optional<String> line = maker(level, dock).selectionFluid();
                            if (filter != chocolateBucket() || !named.equals(Optional.of(CHOCOLATE_ID))
                                    || !line.equals(Optional.of(CHOCOLATE_ID)))
                                throw new VisualTestException("mixing with the filter " + filter + ", the selector "
                                        + "naming " + named + " and the line " + line);
                            LOGGER.info(PREFIX + TAG + "CHECK PASS while the Mixer makes chocolate the Basin's filter "
                                    + "is the chocolate bucket and the selector and the station name the fluid {}",
                                    CHOCOLATE_ID);
                        });
        freezeAt(script, Moment.COLLECT, "the crane carries collected chocolate out of Intake C");
        script.camera(COLLECT_VIEW)
                .shot("selectorfluid-collect")
                .server(TAG + "CHECK the crane carries chocolate from Intake C", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    StackerCraneBlockEntity crane = crane(level, context.origin());
                    TransportJob<ItemKey, RackPosition> job = crane.currentJob().orElseThrow();
                    savedCollect = job.id();
                    savedCollectMb = crane.tank().millibuckets();
                    producedAtSave = order(level, context.origin(), chocolateFirst).produced();
                    LOGGER.info(PREFIX + "{}CHECK PASS the crane carries {} mB of chocolate on collect {} from {}; the "
                            + "first chocolate order counts {} mB so far", TAG, savedCollectMb, savedCollect,
                            job.source(), producedAtSave);
                })
                .server(TAG + "sync the station's goggle summary the frozen ticks hold back", (server, context) -> {
                    WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
                    station.onGoggleObserved();
                    station.sendData();
                })
                .until(TAG + "the client knows the station's fluid return",
                        context -> clientMaker(context).productionSummary().selector().fluidReturn().isPresent(),
                        SYNC_TIMEOUT_TICKS);
        makerGoggles(script, "selectorfluid-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        makerGoggles(script, "selectorfluid-goggles-de", "de_de");
        language.switchTo(script, TAG, "es_es");
        makerGoggles(script, "selectorfluid-goggles-es", "es_es");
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
                    LOGGER.info(PREFIX + TAG + "CHECK PASS after the rejoin the first chocolate order is open again");
                })
                .camera(COLLECT_VIEW)
                .shot("selectorfluid-rejoined");
    }

    private boolean carriesSavedCollect(StackerCraneBlockEntity crane) {
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.id().equals(savedCollect)).isPresent() && crane.tank().millibuckets() == savedCollectMb
                && crane.tank().fluid().equals(Optional.of(chocolate()));
    }

    private void makerGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, MAKER_GOGGLES, label, pos -> pos.offset(MAKER_REL),
                context -> clientMaker(context).productionSummary().selector().fluidReturn().isPresent(), context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(MAKER_REL));
                    List<String> rows = clientMaker(context).selectorGoggleRows().stream()
                            .map(row -> row.component().getString()).toList();
                    for (String row : rows)
                        GoggleShots.requireLine(lines, row);
                    String fluidReturn = WareworksLang.translateDirect(
                            WareworksLang.GOGGLES_PRODUCTION_SELECTOR_FLUID_RETURN,
                            SelectorTexts.position(context.origin().offset(INTAKE_C_REL))).getString();
                    String making = WareworksLang.translateDirect(WareworksLang.GOGGLES_PRODUCTION_SELECTOR_MAKING,
                            SelectorTexts.fluidName(CHOCOLATE_ID)).getString();
                    if (!rows.contains(fluidReturn) || !rows.contains(making))
                        throw new VisualTestException("the selector rows " + rows + " lack '" + fluidReturn + "' or '"
                                + making + "'");
                    if (code.equals("en_us"))
                        englishGoggleRows = rows;
                    else if (rows.equals(englishGoggleRows))
                        throw new VisualTestException("the rows " + rows + " in " + code + " are no translation");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the station's goggles in {} show the fluid return and the "
                            + "line by its fluid: {}", code, rows);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- chapter 6: the alloy line after the switch, then all done ------------------------------------------------------

    private void alloyChapter(VisualScript script) {
        freezeAt(script, Moment.ALLOY, "the Mixer works on the alloy line");
        script.camera(MIXER_VIEW)
                .shot("selectorfluid-alloy")
                .server(TAG + "CHECK the line switched to alloy only after the first chocolate order",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            ProductionOrder<ItemKey, RackPosition> first = order(level, context.origin(),
                                    chocolateFirst);
                            if (switches.size() != 2 || switches.get(1) != AllItems.ANDESITE_ALLOY.get()
                                    || first.state() != ProductionOrderState.COMPLETE)
                                throw new VisualTestException("on the alloy line the switches are " + switches
                                        + " and the first chocolate order is " + first.state());
                            LOGGER.info(PREFIX + TAG + "CHECK PASS the Basin switched chocolate -> alloy only on an "
                                    + "idle, empty Basin after the first chocolate order completed with {} mB",
                                    first.produced());
                        })
                .freeze(false)
                .serverUntil(TAG + "wait until all three orders are done and the warehouse is at rest", this::allDone,
                        ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK the three orders and the switches", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    for (UUID id : List.of(chocolateFirst, alloyOrder, chocolateSecond))
                        if (!finished(controller(level, dock), id))
                            throw new VisualTestException("the order " + id + " ended " + statesSeen.get(id));
                    List<Item> expected = List.of(chocolateBucket(), AllItems.ANDESITE_ALLOY.get(), chocolateBucket());
                    if (!switches.equals(expected))
                        throw new VisualTestException("the Basin's filter went through " + switches);
                    long credited = producedSeen.getOrDefault(chocolateFirst, 0L)
                            + producedSeen.getOrDefault(chocolateSecond, 0L);
                    if (producedSeen.getOrDefault(chocolateFirst, 0L) != BUCKET_MB
                            || producedSeen.getOrDefault(chocolateSecond, 0L) != BUCKET_MB
                            || landed != (long) CHOCOLATE_ORDERS * BUCKET_MB || credited != landed)
                        throw new VisualTestException("the chocolate orders count " + producedSeen + ", the crane "
                                + "landed " + landed + " mB from Intake C");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS chocolate, alloy and chocolate complete; the filter went "
                            + "{} -> {} -> {}; each chocolate order credited exactly {} mB, {} mB landed from Intake C",
                            switches.get(0), switches.get(1), switches.get(2), BUCKET_MB, landed);
                });
        openTerminal(script, "the delivered buckets and the alloy", screen -> true);
        script.client(TAG + "park the mouse", SelectorFluidVisualScenario::parkTerminalMouse)
                .waitTicks(SETTLE_TICKS)
                .shot("selectorfluid-done");
        closeTerminal(script);
    }

    private boolean allDone(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity crane = crane(level, dock);
        if (++progressPolls % PROGRESS_LOG_TICKS == 0)
            LOGGER.info(PREFIX + TAG + "making: {} recipes, {} alloys, landed {} mB, filled {}, bay {} mB, intake {} mB, "
                    + "switches {}, orders {}, reason {}", recipes, alloys, landed, filledBuckets,
                    bay(level, dock, CHOCOLATE_BAY).millibuckets(), intake(level, dock).buffer().millibuckets(),
                    switches, controller.openProductionOrders(), controller.lastPlanReason().orElse(null));
        var buffered = terminal(level, dock).bufferedItems();
        return buffered.count(chocolateBucketKey()) == CHOCOLATE_ORDERS && buffered.count(alloy()) == 1
                && controller.openRequests().isEmpty() && controller.openProductionOrders().isEmpty()
                && crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE;
    }

    // --- the per-tick watch: ledger, rules and frozen moments ----------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        for (int slot : new int[] {HOTBAR_SUGAR, HOTBAR_COCOA, HOTBAR_MILK, HOTBAR_CHOCOLATE, HOTBAR_ANDESITE,
                HOTBAR_NUGGET, HOTBAR_ALLOY})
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
        baseAndesite = baseItems.getOrDefault(ItemKey.of(Items.ANDESITE), 0L);
        baseNuggets = baseItems.getOrDefault(ItemKey.of(Items.IRON_NUGGET), 0L);
        baseMilk = fluid.getOrDefault(milk(), 0L);
        long chocolateNow = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        if (baseMilk != MILK_MB || chocolateNow != 0L || baseItems.getOrDefault(bucket(), 0L) != EMPTY_BUCKETS
                || baseItems.getOrDefault(alloy(), 0L) != 0L || baseItems.getOrDefault(chocolateBucketKey(), 0L) != 0L
                || baseAndesite != ALLOY_STOCK || baseNuggets != ALLOY_STOCK)
            throw new VisualTestException("the baseline is not the built scene: " + SceneItemCensus.describe(baseItems)
                    + " / " + SceneFluidCensus.describe(fluid));
        filterSeen = machine(level, dock).currentFilter().getItem();
        if (filterSeen != Items.AIR)
            throw new VisualTestException("the Basin's filter is " + filterSeen + " before any order");
        idleBefore = true;
        tanksEmptyBefore = true;
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {}, filter {}", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid), filterSeen);
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /** Every server tick: the rejoin check, the rules, the filter, the landings, the ledger, then the armed moment. */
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
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.getNullable(level,
                dock.offset(MAKER_REL));
        if (crane == null || controller == null || station == null)
            throw new VisualTestException("the dock, the controller or the station is gone");
        ServerLevel saved = levelAtSave;
        if (saved != null && saved != level) {
            levelAtSave = null;
            Optional<ProductionOrder<ItemKey, RackPosition>> found = controller.productionOrder(chocolateFirst);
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

        // Rules: no order before the intake is bound, no hold, no timed-out order.
        List<ProductionOrder<ItemKey, RackPosition>> orders = controller.productionOrders();
        if (!intakeBound && !orders.isEmpty())
            throw new VisualTestException("a production order before Intake C was bound: " + orders);
        if (station.selectorHold().isPresent())
            throw new VisualTestException("the station is held: " + station.selectorHold());
        for (ProductionOrder<ItemKey, RackPosition> order : orders)
            statesSeen.put(order.id(), order.state());
        for (ProductionOrder<ItemKey, RackPosition> order : orders)
            if (order.state() == ProductionOrderState.TIMED_OUT || order.state() == ProductionOrderState.CANCELLED)
                throw new VisualTestException("an order ended " + order.state() + ": " + order);

        // The Basin's filter: it changes only after a tick with an idle, empty Basin, and leaves a line only once its
        // order is complete.
        SelectorMachine machine = machine(level, dock);
        Item filter = machine.currentFilter().getItem();
        if (filter != filterSeen) {
            if (!idleBefore || !tanksEmptyBefore)
                throw new VisualTestException("the Basin's filter went from " + filterSeen + " to " + filter
                        + " after a tick with idle=" + idleBefore + ", tanks empty=" + tanksEmptyBefore);
            UUID left = switches.isEmpty() ? null : switches.size() == 1 ? chocolateFirst
                    : switches.size() == 2 ? alloyOrder : chocolateSecond;
            if (left != null && !finished(controller, left))
                throw new VisualTestException("the Basin's filter left " + filterSeen + " for " + filter + " while "
                        + "its order is " + controller.productionOrder(left));
            switches.add(filter);
            LOGGER.info(PREFIX + TAG + "the Basin's filter went from {} to {} (game time {})", filterSeen, filter,
                    level.getGameTime());
            filterSeen = filter;
        }
        idleBefore = machine.idle();
        BasinBlockEntity basin = (BasinBlockEntity) level.getBlockEntity(dock.offset(BASIN));
        tanksEmptyBefore = basin != null && basin.getTanks().getFirst().isEmpty()
                && basin.getTanks().getSecond().isEmpty();

        // Jobs: a FILL starts only once the chocolate bay holds all it fills; every collect is from Intake C.
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        job.filter(running -> running.type() == JobType.FILL && fillsSeen.add(running.id())).ifPresent(fill -> {
            int inBay = bay(level, dock, CHOCOLATE_BAY).millibuckets();
            if (inBay < fill.plannedAmount() * BUCKET_MB)
                throw new VisualTestException("a FILL job of " + fill.plannedAmount() + " buckets starts while the "
                        + "chocolate bay holds " + inBay + " mB: " + fill);
        });
        job.filter(running -> running.type() == JobType.TANK_COLLECT && !running.source().equals(INTAKE_C))
                .ifPresent(other -> {
                    throw new VisualTestException("a collect from somewhere other than Intake C: " + other);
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
        long usedAndesite = baseAndesite - items.getOrDefault(ItemKey.of(Items.ANDESITE), 0L);
        long usedNuggets = baseNuggets - items.getOrDefault(ItemKey.of(Items.IRON_NUGGET), 0L);
        long alloyNow = items.getOrDefault(alloy(), 0L);
        if (usedAndesite != usedNuggets || alloyNow != usedAndesite || alloyNow < alloys)
            throw new VisualTestException("the scene used " + usedAndesite + " andesite and " + usedNuggets
                    + " iron nuggets for " + alloyNow + " andesite alloy");
        alloys = alloyNow;
        long filled = items.getOrDefault(chocolateBucketKey(), 0L);
        filledBuckets = filled;
        Map<ItemKey, Long> expected = SceneItemCensus.plus(baseItems, ItemKey.of(Items.SUGAR), -usedSugar);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.COCOA_BEANS), -usedSugar);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.ANDESITE), -usedAndesite);
        expected = SceneItemCensus.plus(expected, ItemKey.of(Items.IRON_NUGGET), -usedAndesite);
        expected = SceneItemCensus.plus(expected, alloy(), usedAndesite);
        expected = SceneItemCensus.plus(SceneItemCensus.plus(expected, bucket(), -filled), chocolateBucketKey(),
                filled);
        if (!items.equals(expected))
            throw new VisualTestException("items changed beyond the recipes and fills: "
                    + SceneItemCensus.describe(items) + ", the ledger says " + SceneItemCensus.describe(expected));
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        for (FluidKey key : fluid.keySet())
            if (!key.equals(milk()) && !key.equals(chocolate()))
                throw new VisualTestException("a fluid neither milk nor chocolate is in the scene: "
                        + SceneFluidCensus.describe(fluid));
        long milkNow = fluid.getOrDefault(milk(), 0L);
        long chocolateNow = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        long made = (long) PER_RECIPE_MB * recipes;
        if (milkNow + made != baseMilk)
            throw new VisualTestException("milk does not add up: the scene holds " + milkNow + " mB of " + baseMilk
                    + " after " + recipes + " recipes used " + made + " mB");
        if (chocolateNow != made)
            throw new VisualTestException("chocolate does not add up: the scene holds " + chocolateNow + " mB after "
                    + recipes + " recipes made " + made + " mB");

        // Fluid orders: bound to Intake C, never above their amount, never above what the crane landed from there.
        for (ProductionOrder<ItemKey, RackPosition> order : orders) {
            if (!order.makesFluid())
                continue;
            if (!order.selectorBound() || !order.selectorReturn().equals(Optional.of(INTAKE_C)))
                throw new VisualTestException("a fluid order not bound to Intake C: " + order);
            if (order.produced() > order.resultAmount())
                throw new VisualTestException("the fluid order " + order.id() + " counts " + order.produced()
                        + " mB of " + order.resultAmount());
            producedSeen.merge(order.id(), order.produced(), Math::max);
        }
        if (producedTotal() > landed + inFlight)
            throw new VisualTestException("the fluid orders count " + producedTotal() + " mB, the crane landed "
                    + landed + " mB from Intake C (" + inFlight + " mB landing now)");

        // The armed moment.
        CranePhase phase = crane.craneState().phase();
        long now = level.getGameTime();
        if (phase != trackedPhase) {
            trackedPhase = phase;
            phaseSince = now;
        }
        Moment moment = armed;
        if (moment != Moment.NONE && reachedMoment(moment, level, dock, crane, filter, phase, now - phaseSince)) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): phase {}, crane tank {} mB, {} recipes, {} alloys, "
                    + "landed {} mB", moment, now, phase, crane.tank().millibuckets(), recipes, alloys, landed);
        }
    }

    private static boolean reachedMoment(Moment moment, ServerLevel level, BlockPos dock,
            StackerCraneBlockEntity crane, Item filter, CranePhase phase, long inPhase) {
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        boolean mixing = level.getBlockEntity(dock.offset(MIXER)) instanceof MechanicalMixerBlockEntity mixer
                && mixer.running && mixer.runningTicks >= MIXER_DOWN_TICKS;
        return switch (moment) {
            case MIXING -> mixing && filter == chocolateBucket();
            case COLLECT -> job.filter(running -> running.type() == JobType.TANK_COLLECT && running.picked())
                    .isPresent() && crane.tank().fluid().equals(Optional.of(chocolate()))
                    && crane.tank().millibuckets() > 0 && phase == CranePhase.TRAVEL_TO_TARGET && inPhase >= 1;
            case ALLOY -> mixing && filter == AllItems.ANDESITE_ALLOY.get();
            case NONE -> false;
        };
    }

    /**
     * Whether the order {@code id} is complete: complete in the controller's list, or seen complete before it left the
     * list (an order that times out or is cancelled fails the per-tick watch at once).
     */
    private boolean finished(WarehouseControllerBlockEntity controller, UUID id) {
        Optional<ProductionOrder<ItemKey, RackPosition>> found = controller.productionOrder(id);
        if (found.isPresent())
            return found.get().state() == ProductionOrderState.COMPLETE;
        return statesSeen.containsKey(id);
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
        long expectedRecipes = (long) CHOCOLATE_ORDERS * BUCKET_MB / PER_RECIPE_MB;
        if (recipes != expectedRecipes || alloys != 1 || filledBuckets != CHOCOLATE_ORDERS
                || landed != (long) CHOCOLATE_ORDERS * BUCKET_MB || producedTotal() != landed)
            throw new VisualTestException("the run ends with " + recipes + " recipes (expected " + expectedRecipes
                    + "), " + alloys + " alloys, " + filledBuckets + " filled buckets, " + landed + " mB landed, "
                    + producedSeen + " produced");
        LOGGER.info(PREFIX + TAG + "CHECK PASS over {} server ticks: {} mixer recipes made {} mB of chocolate from as "
                + "much milk and {} andesite alloy, the crane landed {} mB from Intake C and the two bound fluid orders "
                + "counted exactly that, {} buckets filled, the filter went {}; census exact on every tick",
                running.ticks(), recipes, PER_RECIPE_MB * recipes, alloys, landed, filledBuckets, switches);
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
                .until(TAG + "the client sees the frozen moment " + moment,
                        context -> context.minecraft().level != null
                                && context.minecraft().level.tickRateManager().isFrozen(), SYNC_TIMEOUT_TICKS);
    }

    private Map<ItemKey, Long> items(ServerLevel level, BlockPos dock) {
        return ChocolateHallLayout.items(level, dock, censusBox);
    }

    // --- screens ---------------------------------------------------------------------------------------------------

    private static void openMaker(VisualScript script) {
        script.camera(AT_MAKER)
                .server(TAG + "open the chocolate station's screen", (server, context) -> {
                    if (!maker(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the chocolate station's screen could not be opened");
                })
                .until(TAG + "wait for the station screen",
                        context -> context.minecraft().screen instanceof WarehouseProductionScreen, SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
    }

    private static void openTerminal(VisualScript script, String what, Predicate<WarehouseTerminalScreen> ready) {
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
        closeScreen(script, "the terminal screen");
    }

    private static void closeScreen(VisualScript script, String what) {
        script.client(TAG + "close " + what, context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null)
                        player.closeContainer();
                })
                .until(TAG + "wait until " + what + " is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS);
    }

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

    // --- build (server thread) ---------------------------------------------------------------------------------------

    private void placeMotors(MinecraftServer server, VisualContext context) {
        BlockPos dock = ChocolateHallLayout.clearAndPlaceMotors(server, context);
        origin = dock;
        censusBox = ChocolateHallLayout.censusBox(dock);
    }

    /**
     * The item return: a Warehouse Input above Intake C, a pulling belt funnel on the Item Drain facing north (it inserts
     * into the block south of it, the input), and a chest of andesite and iron nuggets on the left wall. The funnel is
     * andesite here and brass in {@code selectoroutlet} ({@code brass}), where an output selector sets its filter.
     */
    static void buildItemReturn(MinecraftServer server, VisualContext context, boolean brass) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        var layout = layout(dock);
        if (!layout.rackPos(INPUT_R).equals(dock.offset(INPUT_R_REL)))
            throw new VisualTestException("the item return input would stand at " + layout.rackPos(INPUT_R));
        for (BlockPos free : List.of(layout.rackPos(INPUT_R), dock.offset(RETURN_FUNNEL), dock.offset(SELECTOR_REL),
                layout.rackPos(ALLOY_STORE), ChocolateHallLayout.chestOf(layout, ALLOY_STORE)))
            if (!level.getBlockState(free).isAir())
                throw new VisualTestException("the hall already uses " + free + ": " + level.getBlockState(free));
        level.setBlockAndUpdate(layout.rackPos(INPUT_R), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, inward(layout, INPUT_R)));
        level.setBlockAndUpdate(dock.offset(RETURN_FUNNEL), (brass ? AllBlocks.BRASS_BELT_FUNNEL
                : AllBlocks.ANDESITE_BELT_FUNNEL).getDefaultState()
                .setValue(BeltFunnelBlock.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BeltFunnelBlock.SHAPE, BeltFunnelBlock.Shape.PULLING));
        if (!(level.getBlockState(dock.offset(RETURN_FUNNEL)).getBlock() instanceof BeltFunnelBlock)
                || !(level.getBlockState(dock.offset(DRAIN)).is(AllBlocks.ITEM_DRAIN.get())))
            throw new VisualTestException("the belt funnel does not stand on the drain: "
                    + level.getBlockState(dock.offset(RETURN_FUNNEL)));
        ChocolateHallLayout.placeStorage(level, layout, ALLOY_STORE, new ItemStack(Items.ANDESITE, ALLOY_STOCK));
        IItemHandler chest = level.getCapability(Capabilities.ItemHandler.BLOCK,
                ChocolateHallLayout.chestOf(layout, ALLOY_STORE), null);
        if (chest == null || !ItemHandlerHelper.insertItem(chest, new ItemStack(Items.IRON_NUGGET, ALLOY_STOCK), false)
                .isEmpty())
            throw new VisualTestException("the alloy stock chest refused the iron nuggets");
        if (level.getBlockState(dock.offset(BASIN)).getValue(BlockStateProperties.FACING_HOPPER) != Direction.SOUTH)
            throw new VisualTestException("the Basin's spout turned away from the drain: "
                    + level.getBlockState(dock.offset(BASIN)));
    }

    private static boolean ready(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (controller == null || crane == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked()
                && controller.inputStations().size() == 2 && controller.productionStations().size() == 2
                && controller.fluidInputStations().size() == 1 && controller.countOf(bucket()) == EMPTY_BUCKETS
                && controller.countOf(ItemKey.of(Items.SUGAR)) == STOCK_ITEMS
                && controller.countOf(ItemKey.of(Items.COCOA_BEANS)) == STOCK_ITEMS
                && controller.countOf(ItemKey.of(Items.ANDESITE)) == ALLOY_STOCK
                && controller.countOf(ItemKey.of(Items.IRON_NUGGET)) == ALLOY_STOCK
                && controller.fluidStockIndex().count(milk()) == MILK_MB;
    }

    private static void configure(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = crane(server.overworld(), context.origin());
        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        if (!crane.hasTank())
            throw new VisualTestException("the crane took no tank");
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
        player.getInventory().setItem(HOTBAR_ANDESITE, new ItemStack(Items.ANDESITE));
        player.getInventory().setItem(HOTBAR_NUGGET, new ItemStack(Items.IRON_NUGGET));
        player.getInventory().setItem(HOTBAR_ALLOY, AllItems.ANDESITE_ALLOY.asStack());
        // Two: linking marks the whole stack, the placement takes one, the other binds the returns.
        player.getInventory().setItem(HOTBAR_SELECTORS, WareworksBlocks.RECIPE_SELECTOR.asStack(2));
        player.getInventory().setItem(HOTBAR_EIGHT, AllItems.CREATIVE_BLAZE_CAKE.asStack());
        player.getInventory().selected = HOTBAR_EIGHT;
        player.inventoryMenu.broadcastChanges();
    }

    // --- lookups ---------------------------------------------------------------------------------------------------

    private static ItemKey alloy() {
        return ItemKey.of(AllItems.ANDESITE_ALLOY.get());
    }

    private static RecipeSelectorBlockEntity selector(ServerLevel level, BlockPos dock) {
        RecipeSelectorBlockEntity selector = WareworksBlockEntityTypes.RECIPE_SELECTOR.getNullable(level,
                dock.offset(SELECTOR_REL));
        if (selector == null)
            throw new VisualTestException("no Recipe Selector at " + dock.offset(SELECTOR_REL) + ": "
                    + level.getBlockState(dock.offset(SELECTOR_REL)));
        return selector;
    }

    private static SelectorMachine machine(ServerLevel level, BlockPos dock) {
        return SelectorMachine.resolve(level, dock.offset(BASIN))
                .orElseThrow(() -> new VisualTestException("the Basin is no selector machine"));
    }

    private static ProductionOrder<ItemKey, RackPosition> order(ServerLevel level, BlockPos dock, @Nullable UUID id) {
        if (id == null)
            throw new VisualTestException("an order was never recorded");
        return controller(level, dock).productionOrder(id)
                .orElseThrow(() -> new VisualTestException("the order " + id + " is gone"));
    }
}
