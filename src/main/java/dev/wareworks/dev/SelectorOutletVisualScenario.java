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
import static dev.wareworks.dev.ChocolateHallLayout.PIPES_C;
import static dev.wareworks.dev.ChocolateHallLayout.STOCK_ITEMS;
import static dev.wareworks.dev.ChocolateHallLayout.bay;
import static dev.wareworks.dev.ChocolateHallLayout.bucket;
import static dev.wareworks.dev.ChocolateHallLayout.burner;
import static dev.wareworks.dev.ChocolateHallLayout.chocolate;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucket;
import static dev.wareworks.dev.ChocolateHallLayout.chocolateBucketKey;
import static dev.wareworks.dev.ChocolateHallLayout.controller;
import static dev.wareworks.dev.ChocolateHallLayout.crane;
import static dev.wareworks.dev.ChocolateHallLayout.heat;
import static dev.wareworks.dev.ChocolateHallLayout.intake;
import static dev.wareworks.dev.ChocolateHallLayout.layout;
import static dev.wareworks.dev.ChocolateHallLayout.maker;
import static dev.wareworks.dev.ChocolateHallLayout.milk;
import static dev.wareworks.dev.ChocolateHallLayout.milkId;
import static dev.wareworks.dev.ChocolateHallLayout.overflowChocolate;
import static dev.wareworks.dev.ChocolateHallLayout.terminal;
import static dev.wareworks.dev.SelectorFluidVisualScenario.ALLOY_STORE;
import static dev.wareworks.dev.SelectorFluidVisualScenario.INPUT_R;
import static dev.wareworks.dev.SelectorFluidVisualScenario.INPUT_R_REL;
import static dev.wareworks.dev.SelectorFluidVisualScenario.RETURN_FUNNEL;
import static dev.wareworks.dev.SelectorFluidVisualScenario.SELECTOR_REL;
import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.content.fluids.pipes.SmartFluidPipeBlock;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.content.logistics.funnel.AbstractFunnelBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.RecipeSelectorGoggleSummary;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorOutlet;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.content.selector.SelectorTexts;
import dev.wareworks.content.station.ProductionMenuLayout;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.TerminalFluids;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.core.address.RackPosition;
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
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Scenario "selectoroutlet" (issue #88, ADR-101): <b>Recipe Selectors on a brass funnel and a Smart Fluid Pipe</b>
 * follow the station's product. The chocolate hall of {@code selectorfluid} ({@link ChocolateHallLayout}, unchanged,
 * and {@code selectorfluid}'s item return: a Warehouse Input above Intake C behind a pulling belt funnel on the Item
 * Drain), with two changes in this world only: the belt funnel on the drain is a <b>brass</b> belt funnel, and the pipe
 * of the drain's line right in front of Intake C ({@code (2, 0, -2)}, the x-run) is a <b>Smart Fluid Pipe</b> along x.
 * One heated Basin under a Mixer makes chocolate (1 sugar, 1 cocoa beans, 250 mB milk -> 250 mB chocolate, into Intake
 * C by the drain and its pump) and Andesite Alloy (by the spout onto the drain, which hands it to the belt funnel and
 * the input). The output selectors' plates stand on the belt funnel's top ({@code (1, 2, -3)}) and on the pipe's top
 * ({@code (2, 1, -2)}); setup fails the run if a plate cell is a block the hall builds or stands beside a Basin (R11),
 * and checks that the belt funnel's filter box (on its north face, towards the Basin) is reached past the plate by the
 * ray of the plain clicks, with Create's own {@code testHit}.
 * <p>
 * Every step a player takes is a real one ({@link RealClicks}, {@link ScreenInput}, {@link TerminalOrder}):
 * <ol>
 *   <li>{@code hall};</li>
 *   <li>the machine selector linked, placed on the Basin's north face, the item return input and Intake C bound, all
 *       with sneak-clicks; both patterns written in the station's screen;</li>
 *   <li>a plain use-key click with the linked selector on the belt funnel's filter box: the filter stays empty on the
 *       client and the server, both hands keep their stacks, the action bar says to sneak ({@code plain-click});</li>
 *   <li>a sneak-click on an andesite funnel: refused, no block ({@code andesite-refused});</li>
 *   <li>both output selectors sneak-placed (top faces, standing on the input), the station lists both
 *       ({@code outlets-placed});</li>
 *   <li>chocolate, alloy, chocolate ordered back to back at the terminal; frozen while chocolate flows through the pipe
 *       into Intake C ({@code pipe-chocolate}: pipe and funnel on the chocolate bucket, the funnel closed), the goggles of
 *       both output selectors in English, German and Spanish ({@code goggles-funnel}, {@code goggles-pipe}, {@code -de},
 *       {@code -es}: role line, value, the closed line at the funnel only, no machine line);</li>
 *   <li>a save, quit and rejoin while the crane carries collected chocolate ({@code rejoined}: same collect, credited
 *       once, both output selectors loaded with their role and listed);</li>
 *   <li>frozen while the alloy lies on the drain under the belt funnel ({@code funnel-alloy}: both outputs on the alloy,
 *       the pipe closed);</li>
 *   <li>two hand changes of the belt funnel's filter by real plain clicks on its box while the line runs: an iron ingot
 *       in the main hand ({@code set-back}), then an empty main hand with the linked selector in the off hand (Create
 *       clears the filter, spec R2 as amended); each is set back at once and counted, the selector stays in the off
 *       hand;</li>
 *   <li>all three orders complete ({@code done}).</li>
 * </ol>
 * The plan put the hand changes before the rejoin; they come after the alloy moment here, so the rejoin is of the first
 * chocolate order's collect as in {@code selectorfluid}, and the hand changes run while the alloy line drains and the
 * line switches back.
 * <p>
 * On <b>every server tick</b> ({@link ServerTickWatch}, from the baseline to the end, across the rejoin):
 * {@code selectorfluid}'s ledger (milk, chocolate, sugar, cocoa beans, andesite, iron nuggets, alloy; Basin buffers,
 * the drain's held item and tank, the intake; a funnel has no buffer of its own) exact; the Basin's filter changes only
 * after an idle tick with both tanks empty and leaves a line only once its order is complete; the <b>R11 filter
 * rule</b>, armed from the first tick in which the station has a line and lists both output selectors: at the end of
 * every armed tick both outputs read the station's line key, which is also the Basin's filter; an output that reads
 * another key than the tick before changed in the tick the Basin's filter changed; a declared hand change may leave the
 * funnel off the key for at most one tick; no hold, no timed-out order, no production order before Intake C is bound,
 * no chocolate {@code FILL} before the bay holds it.
 * <p>
 * Grep {@code selectoroutlet: ALL CHECKS PASSED in English and German} (25 {@code selectoroutlet: CHECK PASS} lines) and
 * {@code [WareworksVisual] PASSED: 16 shots}; about 3 minutes including Gradle. Its three {@code Saving and pausing
 * game...} lines come from the three language switches.
 */
public final class SelectorOutletVisualScenario implements VisualScenario {
    public static final String NAME = "selectoroutlet";

    private static final String WORLD_FOLDER = "wareworks_visual_selectoroutlet";
    private static final String TAG = NAME + ": ";

    /** The Smart Fluid Pipe: the x-run of the drain's line right in front of Intake C. */
    static final BlockPos PIPE_REL = new BlockPos(2, 0, -2);
    /** The funnel output selector's plate: on top of the brass belt funnel on the drain. */
    static final BlockPos FUNNEL_PLATE = RETURN_FUNNEL.above();
    /** The pipe output selector's plate: on top of the Smart Fluid Pipe. */
    static final BlockPos PIPE_PLATE = PIPE_REL.above();
    /** An andesite funnel standing on the floor for the refusal, removed after it. */
    static final BlockPos ANDESITE_FUNNEL = new BlockPos(3, 0, -8);
    /**
     * Where the player stands for both outlet sneak-clicks: on top of the item return input. The funnel's click aims at
     * its south top step (the steps further north would show the ray a south face), the pipe's at its east half (the
     * crouched ray must clear the input's top edge).
     */
    private static final Vec3 ON_THE_INPUT = new Vec3(INPUT_R_REL.getX() + 0.5, INPUT_R_REL.getY() + 1.0,
            INPUT_R_REL.getZ() + 0.5);
    /**
     * The eye of the plain clicks on the belt funnel's filter box (relative to the dock): over the left rack wall,
     * north-west of the funnel, so the ray enters the funnel's cell south of the Basin's rim, below the plate and under
     * the funnel's top step.
     */
    private static final Vec3 BOX_EYE = new Vec3(-1.0, 2.8, -3.6);
    /** Where the clicks aim on the funnel's front face, from the box's centre: a little east and down, inside the box. */
    private static final Vec3 BOX_AIM_SHIFT = new Vec3(0.05, -0.1, 0.0);
    /** A flying player's eye above its feet, and half its width. */
    private static final double EYE_HEIGHT = 1.62;
    private static final double HALF_WIDTH = 0.3;

    private static final int BUCKET_MB = 1000;
    private static final int RUN_MB = PER_RECIPE_MB;
    private static final int ALLOY_STOCK = 16;
    private static final int CHOCOLATE_ORDERS = 2;
    private static final int SELECTORS = 4;
    private static final double RAIL_TOP = dev.wareworks.content.crane.WarehouseRailBlock.HEIGHT_PIXELS / 16.0;

    private static final int HOTBAR_SUGAR = 0;
    private static final int HOTBAR_COCOA = 1;
    private static final int HOTBAR_MILK = 2;
    private static final int HOTBAR_CHOCOLATE = 3;
    private static final int HOTBAR_ANDESITE = 4;
    private static final int HOTBAR_NUGGET = 5;
    private static final int HOTBAR_ALLOY = 6;
    private static final int HOTBAR_SELECTORS = 7;
    private static final int HOTBAR_CAKE = 8;
    /** Cobblestone in the off hand during act 3's plain click, so an off-hand retry would show in the filter. */
    private static final int PLAIN_CLICK_OFF_HAND = 5;
    /** Emptied by the baseline: the iron ingot of the first hand change. */
    private static final int HOTBAR_IRON = HOTBAR_SUGAR;
    /** Emptied by the baseline: the empty main hand of the second hand change. */
    private static final int HOTBAR_EMPTY = HOTBAR_COCOA;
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
    private static final CameraView OUTLETS_VIEW = CameraView.of("outlets", 4.6, 3.4, 0.6, 1.6, 0.9, -2.6);
    private static final CameraView PIPE_VIEW = CameraView.of("pipe", 4.6, 2.6, 0.4, 1.8, 0.4, -2.6);
    private static final CameraView FUNNEL_VIEW = CameraView.of("funnel", 3.8, 3.2, -0.4, 1.4, 1.0, -3.0);
    private static final CameraView COLLECT_VIEW = CameraView.of("collect", 0.5, 3.2, 1.8, 0.5, 0.8, -3.0);
    private static final CameraView ANDESITE_VIEW = CameraView.of("andesite", 5.5, 2.6, -5.5, 3.5, 0.4, -8.0);
    /** Goggles: from east and above, at the funnel plate's top face. */
    private static final CameraView FUNNEL_GOGGLES = CameraView.of("goggles-funnel", 3.0, 3.4, -1.6, 1.5, 2.12, -2.5);
    /** Goggles: from east and above, at the pipe plate's top face. */
    private static final CameraView PIPE_GOGGLES = CameraView.of("goggles-pipe", 4.2, 2.6, -0.6, 2.5, 1.2, -1.5);

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, PIPE_CHOCOLATE, COLLECT, FUNNEL_ALLOY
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
    private int intakeMbBefore;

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
    private final Map<UUID, ProductionOrderState> statesSeen = new HashMap<>();

    // The Basin's filter, as the last tick left it (server thread).
    private Item filterSeen = Items.AIR;
    private boolean idleBefore;
    private boolean tanksEmptyBefore;
    private final List<Item> switches = new ArrayList<>();

    // The output filters (R11, server thread).
    private volatile boolean outletsArmed;
    private Item funnelSeen = Items.AIR;
    private Item pipeSeen = Items.AIR;
    private volatile int funnelSwitches;
    private volatile int pipeSwitches;
    /** Declared hand changes of the funnel's filter not yet set back. */
    private volatile int handAllowance;
    private int funnelOffTicks;
    private volatile int funnelOffSeen;
    private volatile int setBacksBefore;
    private volatile int offHandCount;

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

    // The plain click of act 3.
    private volatile int selectorsBefore;

    private final Map<String, List<String>> englishGoggleLines = new HashMap<>();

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "selectoroutlet run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the chocolate hall", ChocolateHallLayout::build)
                .server(TAG + "add the item return input, its brass belt funnel on the drain and the alloy stock",
                        (server, context) -> SelectorFluidVisualScenario.buildItemReturn(server, context, true))
                .server(TAG + "make the x-run in front of Intake C a Smart Fluid Pipe, stand an andesite funnel on the "
                        + "floor, check the plate cells", SelectorOutletVisualScenario::buildOutlets)
                .serverUntil(TAG + "wait until the warehouse knows every member and its stock",
                        SelectorOutletVisualScenario::ready, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit the crane's tank", SelectorOutletVisualScenario::configure)
                .server(TAG + "the player flies, wears goggles and holds the pattern items, the selectors and a cake",
                        SelectorOutletVisualScenario::equipPlayer)
                .server(TAG + "CHECK the belt funnel's filter box is reached past the plate",
                        SelectorOutletVisualScenario::checkBoxReachable);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CAKE, "the creative blaze cake",
                stack -> stack.is(AllItems.CREATIVE_BLAZE_CAKE.get()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the Blaze Burner with the creative blaze cake", BURNER,
                Direction.WEST, new Vec3(-0.55, 1.8, 0.0)));
        script.serverUntil(TAG + "wait until the burner is creative and kindled",
                        (server, context) -> heat(server.overworld(), context.origin()) == HeatLevel.KINDLED,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "the burner is creative; the cake's slot is emptied", (server, context) -> {
                    if (!burner(server.overworld(), context.origin()).isCreative())
                        throw new VisualTestException("the burner is kindled but not creative");
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_CAKE, ItemStack.EMPTY);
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
        plainClickChapter(script);
        andesiteChapter(script);
        outletChapter(script);
        orderChapter(script);
        pipeChapter(script);
        rejoinChapter(script);
        alloyChapter(script);
        handChangeChapter(script);
        doneChapter(script);
        script.server(TAG + "stop the ledger and prove the orders and the output filters", this::finishLedger)
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English "
                        + "and German (output selectors on a brass belt funnel and a Smart Fluid Pipe at a Recipe "
                        + "Selector Basin making chocolate and andesite alloy: a plain click with the selector caught, an "
                        + "andesite funnel refused, both placed with real sneak-clicks, the funnel and the pipe on the "
                        + "station's line key at the end of every tick from the first line, switched with the Basin "
                        + "only, two hand changes set back at once, both kept across a save and rejoin, Spanish goggles "
                        + "too, item and fluid ledger exact on every tick)"));
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT, "recipes=%d alloys=%d filled=%d landed=%d "
                + "switches=%s funnel=%d pipe=%d armed=%s moment=%s", recipes, alloys, filledBuckets, landed,
                switches.size(), funnelSwitches, pipeSwitches, outletsArmed, reached));
        var level = context.minecraft().level;
        BlockPos dock = origin;
        if (level != null && dock != null && level.getBlockEntity(dock) instanceof StackerCraneBlockEntity crane)
            status.append(" phase=").append(crane.craneState().phase()).append(" tank=")
                    .append(crane.hasTank() ? crane.tank().fluid().map(FluidKey::toString).orElse("empty") + "/"
                            + crane.tank().millibuckets() : "none");
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- act 2: the machine selector placed, both returns bound ---------------------------------------------------------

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
        RealClicks.sneakClick(script, NAME, "Intake C", INTAKE_C_REL, Direction.WEST, new Vec3(0.0, 0.6, 0.5),
                new Vec3(0.5, RAIL_TOP, INTAKE_C_REL.getZ() + 1.4));
        RequesterVisualScenario.actionBar(script, "Intake C bound as the fluid return",
                context -> message(context, WareworksLang.SELECTOR_BOUND_FLUID_RETURN, MAKER_REL));
        script.server(TAG + "CHECK the selector stands on the Basin and both returns are bound", (server, context) -> {
            ServerLevel level = server.overworld();
            BlockPos dock = context.origin();
            WarehouseProductionBlockEntity station = maker(level, dock);
            RecipeSelectorBlockEntity selector = selector(level, dock, SELECTOR_REL);
            if (!selector.machinePos().equals(dock.offset(BASIN)) || selector.role() != SelectorRole.MACHINE
                    || station.selectorMode() != SelectorMode.LOCAL
                    || !station.selectorReturnInput().equals(Optional.of(dock.offset(INPUT_R_REL)))
                    || !station.selectorFluidReturn().equals(Optional.of(dock.offset(INTAKE_C_REL)))
                    || !station.selectorOutlets().isEmpty())
                throw new VisualTestException("the selector faces " + selector.machinePos() + " as "
                        + selector.role() + ", the station is " + station.selectorMode() + " returning items through "
                        + station.selectorReturnInput() + " and fluid through " + station.selectorFluidReturn()
                        + " with the outputs " + station.selectorOutlets());
            intakeBound = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS sneak-clicks linked the selector, placed it on the Basin as the "
                    + "machine selector (kind {}) and bound the item return input and Intake C; no output selector yet",
                    station.selectorMachineKind());
        });
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** A selector message naming the block at {@code relative} the way the selector's messages do: "x, y, z". */
    private static Component message(VisualContext context, String key, BlockPos relative) {
        BlockPos pos = context.origin().offset(relative);
        return WareworksLang.translateDirect(key, Component.literal(pos.getX() + ", " + pos.getY() + ", "
                + pos.getZ()));
    }

    // --- act 2: both patterns written in the station's screen -----------------------------------------------------------

    private void patternChapter(VisualScript script) {
        openMaker(script);
        FeederVisualScenario.patternEntry(script, CHOCOLATE_SLOT, HOTBAR_SUGAR, Items.SUGAR, 0);
        FeederVisualScenario.patternEntry(script, CHOCOLATE_SLOT, HOTBAR_COCOA, Items.COCOA_BEANS, 1);
        carriedClick(script, HOTBAR_MILK, () -> Items.MILK_BUCKET, "milk bucket", "fluid cell 0",
                screen -> ScreenInput.productionFluidCell(screen, 0),
                screen -> screen.state().fluid(CHOCOLATE_SLOT, 0).filter(cell -> cell.fluid().equals(milkId()))
                        .isPresent());
        scrollFluid(script, RUN_MB);
        carriedClick(script, HOTBAR_CHOCOLATE, ChocolateHallLayout::chocolateBucket, "chocolate bucket",
                "the result cell", ScreenInput::productionResultCell,
                screen -> screen.state().fluidResult(CHOCOLATE_SLOT).filter(cell -> cell.fluid().equals(CHOCOLATE_ID))
                        .isPresent());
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
            if (!entryIs(state, CHOCOLATE_SLOT, 0, Items.SUGAR) || !entryIs(state, CHOCOLATE_SLOT, 1, Items.COCOA_BEANS)
                    || milk.isEmpty() || !milk.get().equals(new FluidCell(milkId(), RUN_MB))
                    || !made.equals(Optional.of(new FluidCell(CHOCOLATE_ID, RUN_MB)))
                    || state.result(CHOCOLATE_SLOT).isPresent())
                throw new VisualTestException("the chocolate pattern reads " + state.entry(CHOCOLATE_SLOT, 0) + ", "
                        + state.entry(CHOCOLATE_SLOT, 1) + ", " + milk + " -> " + made);
            if (!entryIs(state, ALLOY_SLOT, 0, Items.ANDESITE) || !entryIs(state, ALLOY_SLOT, 1, Items.IRON_NUGGET)
                    || !entryIs(state, ALLOY_SLOT, ProductionMenuLayout.RESULT_CELL, AllItems.ANDESITE_ALLOY.get()))
                throw new VisualTestException("the alloy pattern reads " + state.entry(ALLOY_SLOT, 0) + ", "
                        + state.entry(ALLOY_SLOT, 1) + " -> " + state.entry(ALLOY_SLOT,
                        ProductionMenuLayout.RESULT_CELL));
            LOGGER.info(PREFIX + TAG + "CHECK PASS the patterns read 1 sugar, 1 cocoa beans, {} -> {} and 1 andesite, "
                    + "1 iron nugget -> 1 andesite alloy", milk.get(), made.get());
        });
        closeScreen(script, "the station screen");
        script.server(TAG + "CHECK the selector accepts both patterns", (server, context) -> {
                    WarehouseProductionBlockEntity station = maker(server.overworld(), context.origin());
                    if (station.selectorCheck(CHOCOLATE_SLOT).orElse(null) != SelectorRecipeCheck.Verdict.VALID
                            || station.selectorCheck(ALLOY_SLOT).orElse(null) != SelectorRecipeCheck.Verdict.VALID)
                        throw new VisualTestException("the selector checks the patterns as "
                                + station.selectorCheck(CHOCOLATE_SLOT) + " and " + station.selectorCheck(ALLOY_SLOT));
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the Basin's selector accepts the chocolate pattern and the "
                            + "alloy pattern: both VALID");
                })
                .server(TAG + "put the pattern items away, take the baseline and start the per-tick ledger",
                        this::startLedger);
    }

    private static boolean entryIs(ProductionScreenState state, int slot, int cell, Item item) {
        return state.entry(slot, cell).filter(entry -> entry.key().equals(ItemKey.of(item)) && entry.count() == 1
                && !entry.filter()).isPresent();
    }

    /** Picks {@code item} up, clicks it onto a cell and puts it back: the cell is a ghost, nothing is taken. */
    private static void carriedClick(VisualScript script, int hotbar, java.util.function.Supplier<Item> held, String item,
            String cell, java.util.function.Function<WarehouseProductionScreen, ScreenInput.Point> where,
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

    // --- act 3: a plain click with the selector on the belt funnel's filter box ----------------------------------------

    private void plainClickChapter(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_SELECTORS, "the linked Recipe Selectors",
                stack -> stack.is(WareworksBlocks.RECIPE_SELECTOR.asItem()));
        script.server(TAG + "note the selectors in hand; cobblestone into the off hand", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            selectorsBefore = player.getMainHandItem().getCount();
            if (!player.getOffhandItem().isEmpty() || selectorsBefore < 3)
                throw new VisualTestException("the player holds " + player.getMainHandItem() + " and "
                        + player.getOffhandItem() + " before the plain click");
            // Review Focus #2: a real client retries a use click that did not FAIL with the off hand, and Create
            // writes a held item into the filter. With an empty off hand that retry would be Create's empty-hand
            // click on an empty filter, which looks the same as a caught click; with cobblestone it would not.
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COBBLESTONE, PLAIN_CLICK_OFF_HAND));
            player.inventoryMenu.broadcastChanges();
        });
        script.until(TAG + "the client holds the cobblestone in the off hand", context -> {
            LocalPlayer player = context.minecraft().player;
            return player != null && plainClickOffHand(player.getOffhandItem());
        }, SYNC_TIMEOUT_TICKS);
        clickFunnelBox(script, "with the linked Recipe Selector");
        RequesterVisualScenario.actionBar(script, "the plain click on the belt funnel",
                context -> WareworksLang.translateDirect(WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET));
        script.server(TAG + "CHECK the server kept the filter and both hands", (server, context) -> {
                    check();
                    ServerPlayer player = context.serverPlayer(server);
                    Item filter = outletFilter(server.overworld(), context.origin(), RETURN_FUNNEL);
                    if (filter != Items.AIR || !player.getMainHandItem().is(WareworksBlocks.RECIPE_SELECTOR.asItem())
                            || player.getMainHandItem().getCount() != selectorsBefore
                            || !plainClickOffHand(player.getOffhandItem()))
                        throw new VisualTestException("after the plain click the funnel's filter is " + filter
                                + ", the hands hold " + player.getMainHandItem() + " and " + player.getOffhandItem());
                })
                .client(TAG + "CHECK the client kept the filter and both hands", context -> {
                    LocalPlayer player = Objects.requireNonNull(context.minecraft().player, "player");
                    ItemStack filter = clientFilter(context, RETURN_FUNNEL);
                    if (!filter.isEmpty() || !player.getMainHandItem().is(WareworksBlocks.RECIPE_SELECTOR.asItem())
                            || player.getMainHandItem().getCount() != selectorsBefore
                            || !plainClickOffHand(player.getOffhandItem()))
                        throw new VisualTestException("the client shows the filter " + filter + " and the hands "
                                + player.getMainHandItem() + " and " + player.getOffhandItem());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a plain click with the linked selector on the belt "
                            + "funnel's filter box is caught: the filter stays empty on the client and the server, the {} "
                            + "selectors stay in the main hand, the {} cobblestone stay in the off hand (no off-hand retry wrote "
                            + "them into the filter), the action bar says to sneak", selectorsBefore,
                            PLAIN_CLICK_OFF_HAND);
                })
                .shotWithGui("selectoroutlet-plain-click")
                .server(TAG + "take the cobblestone out of the off hand again", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                    player.inventoryMenu.broadcastChanges();
                });
        script.until(TAG + "the client's off hand is empty again", context -> {
            LocalPlayer player = context.minecraft().player;
            return player != null && player.getOffhandItem().isEmpty();
        }, SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** The off hand of act 3's plain click: exactly the cobblestone put there, nothing taken, nothing swapped. */
    private static boolean plainClickOffHand(ItemStack offHand) {
        return offHand.is(Items.COBBLESTONE) && offHand.getCount() == PLAIN_CLICK_OFF_HAND;
    }

    /**
     * A real plain right-click on the brass belt funnel's filter box: the camera on the north face from the north-west
     * (the Basin stands north of the funnel), the crosshair checked on the box with Create's own hit test, the
     * teleport confirmed, one press of the use key.
     */
    private void clickFunnelBox(VisualScript script, String what) {
        String label = "the belt funnel's filter box " + what;
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.fly(script, NAME);
        script.camera(label, context -> {
            Vec3 aim = boxAim(Objects.requireNonNull(context.minecraft().level, "level"), context.origin())
                    .subtract(Vec3.atLowerCornerOf(context.origin()));
            return new CameraView(label, BOX_EYE, aim);
        }).client(TAG + "look at the filter box from where the eye really is", context -> {
            LocalPlayer player = Objects.requireNonNull(context.minecraft().player, "player");
            Vec3 look = boxAim(Objects.requireNonNull(context.minecraft().level, "level"), context.origin())
                    .subtract(player.getEyePosition());
            float yaw = (float) (Math.toDegrees(Math.atan2(look.z, look.x)) - 90.0);
            float pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.yRotO = yaw;
            player.xRotO = pitch;
        }).waitTicks(2);
        ArmVisualScenario.untilOrFail(script, TAG + "the crosshair is on the belt funnel's filter box",
                SelectorOutletVisualScenario::onFunnelBox, RealClicks.AIM_TIMEOUT_TICKS,
                SelectorOutletVisualScenario::describeAim);
        script.serverUntil(TAG + "the server has the player's answer to every teleport",
                (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)), SYNC_TIMEOUT_TICKS);
        RequesterVisualScenario.useKey(script, label);
        script.waitTicks(SETTLE_TICKS);
    }

    /** Where the belt funnel's filter box is, in the world: Create's slot position on the funnel's front face. */
    private static Vec3 boxPoint(net.minecraft.world.level.Level level, BlockPos dock) {
        BlockPos pos = dock.offset(RETURN_FUNNEL);
        FilteringBehaviour filter = BlockEntityBehaviour.get(level, pos, FilteringBehaviour.TYPE);
        if (filter == null)
            throw new VisualTestException("the belt funnel has no filter");
        Direction front = AbstractFunnelBlock.getFunnelFacing(level.getBlockState(pos));
        if (filter.getSlotPositioning() instanceof ValueBoxTransform.Sided sided)
            sided.fromSide(front);
        Vec3 local = filter.getSlotPositioning().getLocalOffset(level, pos, level.getBlockState(pos));
        if (local == null)
            throw new VisualTestException("the belt funnel's filter box has no position");
        return Vec3.atLowerCornerOf(pos).add(local);
    }

    private static String describeAim(VisualContext context) {
        LocalPlayer player = Objects.requireNonNull(context.minecraft().player, "player");
        ClientLevel level = Objects.requireNonNull(context.minecraft().level, "level");
        Vec3 eye = player.getEyePosition();
        Vec3 aim = boxAim(level, context.origin());
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(aim.subtract(eye).scale(2.0)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return "the crosshair hits " + ArmVisualScenario.describeHit(context) + "; the eye is at " + eye + " looking "
                + player.getLookAngle() + " (aim " + aim + "), a clip towards the aim hits " + hit.getType() + " "
                + hit.getBlockPos() + " " + hit.getDirection() + " at " + hit.getLocation() + ", the funnel is "
                + level.getBlockState(context.origin().offset(RETURN_FUNNEL)) + ", reach "
                + player.blockInteractionRange();
    }

    /** The point the plain clicks aim at: the box's centre moved onto the funnel's front face (north, z = 0.5). */
    private static Vec3 boxAim(net.minecraft.world.level.Level level, BlockPos dock) {
        BlockPos pos = dock.offset(RETURN_FUNNEL);
        Vec3 local = boxPoint(level, dock).subtract(Vec3.atLowerCornerOf(pos)).add(BOX_AIM_SHIFT);
        return Vec3.atLowerCornerOf(pos).add(local.x, local.y, 0.5);
    }

    /** Whether the crosshair hits the belt funnel's filter box, by Create's own hit test of its front face. */
    private static boolean onFunnelBox(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(context.minecraft().hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK)
            return false;
        BlockPos pos = context.origin().offset(RETURN_FUNNEL);
        return hit.getBlockPos().equals(pos) && onBox(level, pos, hit);
    }

    private static boolean onBox(net.minecraft.world.level.Level level, BlockPos pos, BlockHitResult hit) {
        FilteringBehaviour filter = BlockEntityBehaviour.get(level, pos, FilteringBehaviour.TYPE);
        if (filter == null)
            return false;
        Direction front = AbstractFunnelBlock.getFunnelFacing(level.getBlockState(pos));
        if (hit.getDirection() != front)
            return false;
        if (filter.getSlotPositioning() instanceof ValueBoxTransform.Sided sided)
            sided.fromSide(hit.getDirection());
        return filter.testHit(hit.getLocation());
    }

    /**
     * Setup (R11): the ray of the plain clicks reaches the belt funnel's filter box on its front face, at a point
     * Create's hit test accepts, and passes the funnel output selector's plate (its outline for facing down at the plate
     * cell) without touching it.
     */
    private static void checkBoxReachable(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        Vec3 slot = boxAim(level, dock);
        Vec3 eye = Vec3.atLowerCornerOf(dock).add(BOX_EYE);
        AABB body = new AABB(eye.x - HALF_WIDTH, eye.y - EYE_HEIGHT, eye.z - HALF_WIDTH, eye.x + HALF_WIDTH,
                eye.y + 0.18, eye.z + HALF_WIDTH);
        if (!level.noCollision(body))
            throw new VisualTestException("a player with its eye at " + eye + " would stand in a block");
        Vec3 end = eye.add(slot.subtract(eye).scale(2.0));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                context.serverPlayer(server)));
        BlockPos funnel = dock.offset(RETURN_FUNNEL);
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(funnel) || !onBox(level, funnel, hit))
            throw new VisualTestException("the ray from " + eye + " to the belt funnel's filter box at " + slot
                    + " hits " + hit.getType() + " " + hit.getBlockPos() + " " + hit.getDirection() + " at "
                    + hit.getLocation() + ", not the box");
        BlockPos plate = dock.offset(FUNNEL_PLATE);
        VoxelShape plateShape = WareworksBlocks.RECIPE_SELECTOR.getDefaultState()
                .setValue(RecipeSelectorBlock.FACING, Direction.DOWN).getShape(level, plate);
        if (plateShape.clip(eye, hit.getLocation(), plate) != null)
            throw new VisualTestException("the funnel output selector's plate at " + plate + " would cover the ray to "
                    + "the filter box");
        LOGGER.info(PREFIX + TAG + "CHECK PASS the belt funnel's filter box is reached from {} at {} ({} face, "
                + "Create's hit test), past the planned plate at {}", eye, hit.getLocation(), hit.getDirection(), plate);
    }

    // --- act 4: an andesite funnel refused -----------------------------------------------------------------------------

    private void andesiteChapter(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.sneakClick(script, NAME, "the andesite funnel", ANDESITE_FUNNEL, Direction.UP,
                new Vec3(0.5, 0.5, 0.5), new Vec3(ANDESITE_FUNNEL.getX() + 0.5, 0.0, ANDESITE_FUNNEL.getZ() + 1.4));
        RequesterVisualScenario.actionBar(script, "the andesite funnel refused",
                context -> WareworksLang.translateDirect(WareworksLang.SELECTOR_REFUSED_OUTLET_NOT_FILTERING));
        script.server(TAG + "CHECK the andesite funnel got no selector", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    if (!level.getBlockState(dock.offset(ANDESITE_FUNNEL.above())).isAir()
                            || !maker(level, dock).selectorOutlets().isEmpty())
                        throw new VisualTestException("the andesite funnel got " + level.getBlockState(
                                dock.offset(ANDESITE_FUNNEL.above())) + ", the station lists "
                                + maker(level, dock).selectorOutlets());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a sneak-click on an andesite funnel is refused: no block, no "
                            + "output selector, the action bar says it has no filter");
                })
                .camera(ANDESITE_VIEW)
                .shotWithGui("selectoroutlet-andesite-refused")
                .server(TAG + "take the andesite funnel away", (server, context) -> server.overworld()
                        .removeBlock(context.origin().offset(ANDESITE_FUNNEL), false));
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- act 5: both output selectors placed ---------------------------------------------------------------------------

    private void outletChapter(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RequesterVisualScenario.selectHotbar(script, HOTBAR_SELECTORS, "the linked Recipe Selectors",
                stack -> stack.is(WareworksBlocks.RECIPE_SELECTOR.asItem()));
        RealClicks.sneakClick(script, NAME, "the brass belt funnel's top", RETURN_FUNNEL, Direction.UP,
                new Vec3(0.5, 0.95, 0.8), ON_THE_INPUT);
        RequesterVisualScenario.actionBar(script, "the funnel output selector placed",
                context -> message(context, WareworksLang.SELECTOR_PLACED_OUTLET, MAKER_REL));
        RealClicks.sneakClick(script, NAME, "the Smart Fluid Pipe's top", PIPE_REL, Direction.UP,
                new Vec3(0.8, 1.0, 0.5), ON_THE_INPUT.add(0.2, 0.0, 0.0));
        RequesterVisualScenario.actionBar(script, "the pipe output selector placed",
                context -> message(context, WareworksLang.SELECTOR_PLACED_OUTLET, MAKER_REL));
        script.server(TAG + "CHECK both output selectors are placed and listed", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    RecipeSelectorBlockEntity funnel = selector(level, dock, FUNNEL_PLATE);
                    RecipeSelectorBlockEntity pipe = selector(level, dock, PIPE_PLATE);
                    WarehouseProductionBlockEntity station = maker(level, dock);
                    requireOutlet(funnel, SelectorOutlet.Kind.FUNNEL, dock.offset(RETURN_FUNNEL), dock);
                    requireOutlet(pipe, SelectorOutlet.Kind.SMART_PIPE, dock.offset(PIPE_REL), dock);
                    if (!station.selectorOutlets().equals(List.of(dock.offset(FUNNEL_PLATE), dock.offset(PIPE_PLATE))))
                        throw new VisualTestException("the station lists the outputs " + station.selectorOutlets());
                    Item funnelFilter = outletFilter(level, dock, RETURN_FUNNEL);
                    Item pipeFilter = outletFilter(level, dock, PIPE_REL);
                    if (station.selection().isPresent() || funnelFilter != Items.AIR || pipeFilter != Items.AIR)
                        throw new VisualTestException("before any line the station selects " + station.selection()
                                + ", the funnel reads " + funnelFilter + " and the pipe " + pipeFilter);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS sneak-clicks placed an output selector on the brass belt "
                            + "funnel (FUNNEL) and one on the Smart Fluid Pipe (SMART_PIPE); the station lists both; "
                            + "without a line both filters stay empty");
                })
                .camera(OUTLETS_VIEW)
                .shot("selectoroutlet-outlets-placed");
        GoggleShots.reach(script, NAME, 0.0);
    }

    private static void requireOutlet(RecipeSelectorBlockEntity selector, SelectorOutlet.Kind kind, BlockPos faced,
            BlockPos dock) {
        if (selector.role() != SelectorRole.OUTLET || !selector.outletKind().equals(Optional.of(kind))
                || !selector.machinePos().equals(faced)
                || !selector.linkedStation().equals(Optional.of(dock.offset(MAKER_REL))))
            throw new VisualTestException("the selector at " + selector.getBlockPos() + " is " + selector.role() + " "
                    + selector.outletKind() + " facing " + selector.machinePos() + " for " + selector.linkedStation());
    }

    // --- act 6: three orders back to back ---------------------------------------------------------------------------

    private void orderChapter(VisualScript script) {
        openTerminal(script, "the chocolate as makeable",
                screen -> row(screen).filter(found -> found.state() == FluidRowState.MAKEABLE).isPresent()
                        && screen.entry(alloy()).isPresent());
        amount(script, 1);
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
        closeScreen(script, "the terminal screen");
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

    // --- act 6: chocolate through the pipe, the outlets' goggles -----------------------------------------------------

    private void pipeChapter(VisualScript script) {
        freezeAt(script, Moment.PIPE_CHOCOLATE, "chocolate flows through the Smart Fluid Pipe into Intake C");
        script.camera(PIPE_VIEW)
                .shot("selectoroutlet-pipe-chocolate")
                .server(TAG + "CHECK the pipe passes the chocolate and the funnel is closed", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    Item pipe = outletFilter(level, dock, PIPE_REL);
                    Item funnel = outletFilter(level, dock, RETURN_FUNNEL);
                    FilteringBehaviour pipeFilter = SelectorOutlet.resolve(level, dock.offset(PIPE_REL)).orElseThrow()
                            .filter();
                    boolean passesChocolate = pipeFilter.test(new net.neoforged.neoforge.fluids.FluidStack(
                            ChocolateHallLayout.chocolateFluid(), RUN_MB));
                    boolean passesMilk = pipeFilter.test(new net.neoforged.neoforge.fluids.FluidStack(
                            ChocolateHallLayout.milkFluid(), RUN_MB));
                    if (pipe != chocolateBucket() || funnel != chocolateBucket() || !passesChocolate || passesMilk
                            || !selector(level, dock, PIPE_PLATE).createSummary().filterFluid()
                                    .equals(Optional.of(CHOCOLATE_ID)))
                        throw new VisualTestException("on the chocolate line the pipe reads " + pipe + " (chocolate "
                                + passesChocolate + ", milk " + passesMilk + ") and the funnel " + funnel);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS while chocolate flows into Intake C ({} mB there) the "
                            + "Smart Fluid Pipe and the belt funnel read the chocolate bucket: the pipe passes chocolate, "
                            + "not milk", intake(level, dock).buffer().millibuckets());
                });
        syncOutletSummaries(script);
        script.until(TAG + "the client knows both outputs on the chocolate line", context ->
                        clientSummary(context, FUNNEL_PLATE).closed() && !clientSummary(context, PIPE_PLATE).closed()
                                && clientSummary(context, PIPE_PLATE).filterFluid().equals(Optional.of(CHOCOLATE_ID)),
                        SYNC_TIMEOUT_TICKS)
                .client(TAG + "CHECK the client reads the funnel closed and the pipe open", context -> LOGGER.info(
                        PREFIX + TAG + "CHECK PASS on the client the funnel output selector says closed on the "
                                + "chocolate line, the pipe output selector names the fluid {}", CHOCOLATE_ID));
        outletGoggles(script, "en_us", "");
        language.switchTo(script, TAG, "de_de");
        outletGoggles(script, "de_de", "-de");
        language.switchTo(script, TAG, "es_es");
        outletGoggles(script, "es_es", "-es");
        language.switchTo(script, TAG, "en_us");
    }

    private void syncOutletSummaries(VisualScript script) {
        script.server(TAG + "sync the output selectors' goggle summaries the frozen ticks hold back",
                (server, context) -> {
                    for (BlockPos plate : List.of(FUNNEL_PLATE, PIPE_PLATE)) {
                        RecipeSelectorBlockEntity selector = selector(server.overworld(), context.origin(), plate);
                        selector.onGoggleObserved();
                        selector.sendData();
                    }
                });
    }

    private void outletGoggles(VisualScript script, String code, String suffix) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        syncOutletSummaries(script);
        outletGoggle(script, code, "selectoroutlet-goggles-funnel" + suffix, FUNNEL_GOGGLES, FUNNEL_PLATE, true);
        outletGoggle(script, code, "selectoroutlet-goggles-pipe" + suffix, PIPE_GOGGLES, PIPE_PLATE, false);
        GoggleShots.reach(script, NAME, 0.0);
    }

    private void outletGoggle(VisualScript script, String code, String label, CameraView view, BlockPos plate,
            boolean closed) {
        GoggleShots.shot(script, NAME, view, label, pos -> pos.offset(plate), context -> {
            RecipeSelectorGoggleSummary summary = clientSummary(context, plate);
            return summary.role() == SelectorRole.OUTLET && summary.filterKnown() && summary.closed() == closed
                    && summary.filterFluid().equals(Optional.of(CHOCOLATE_ID));
        }, context -> {
            List<String> lines = GoggleShots.lines(context, context.origin().offset(plate));
            RecipeSelectorGoggleSummary summary = clientSummary(context, plate);
            String role = summary.roleLine().orElseThrow().getString();
            String value = WareworksLang.translateDirect(WareworksLang.GOGGLES_SELECTOR_FILTER,
                    SelectorTexts.fluidName(CHOCOLATE_ID)).getString();
            String closedLine = WareworksLang.translateDirect(WareworksLang.SELECTOR_GOGGLES_OUTLET_CLOSED).getString();
            GoggleShots.requireLine(lines, role);
            GoggleShots.requireLine(lines, value);
            if (closed)
                GoggleShots.requireLine(lines, closedLine);
            else
                GoggleShots.requireNoLine(lines, closedLine);
            String machine = machineLinePrefix();
            if (!machine.isEmpty())
                GoggleShots.requireNoLine(lines, machine);
            if (summary.showsMachineLine())
                throw new VisualTestException("the output selector's summary shows a machine line: " + summary);
            if (code.equals("en_us"))
                englishGoggleLines.put(label, lines);
            else if (lines.equals(englishGoggleLines.get(label.substring(0, label.lastIndexOf('-')))))
                throw new VisualTestException("the goggle lines " + lines + " in " + code + " are no translation");
            LOGGER.info(PREFIX + TAG + "CHECK PASS the goggles of {} in {} show the role line, the value{} and no "
                    + "machine line: {}", label, code, closed ? ", the closed line" : "", lines);
        });
    }

    /** The machine line's text up to its first name ("Machine: " in English), for a check that it is absent. */
    private static String machineLinePrefix() {
        String full = WareworksLang.translateDirect(WareworksLang.GOGGLES_SELECTOR_MACHINE, "\u0001", "\u0001")
                .getString();
        int cut = full.indexOf('\u0001');
        return (cut < 0 ? full : full.substring(0, cut)).strip();
    }

    // --- act 8: a save, quit and rejoin while the crane carries collected chocolate -----------------------------------

    private void rejoinChapter(VisualScript script) {
        freezeAt(script, Moment.COLLECT, "the crane carries collected chocolate out of Intake C");
        script.server(TAG + "save the world while the crane carries the collected chocolate", (server, context) -> {
            check();
            ServerLevel level = server.overworld();
            StackerCraneBlockEntity crane = crane(level, context.origin());
            TransportJob<ItemKey, RackPosition> job = crane.currentJob().orElseThrow();
            savedCollect = job.id();
            savedCollectMb = crane.tank().millibuckets();
            producedAtSave = order(level, context.origin(), chocolateFirst).produced();
            if (!carriesSavedCollect(crane))
                throw new VisualTestException("the crane does not carry its collect at the save: "
                        + crane.tank().millibuckets() + " mB, job " + crane.currentJob());
            LOGGER.info(PREFIX + "{}the crane carries {} mB of chocolate on collect {} from {}; the first chocolate "
                    + "order counts {} mB so far", TAG, savedCollectMb, savedCollect, job.source(), producedAtSave);
            rejoinChecked = false;
            levelAtSave = level;
            trackedPhase = null;
            server.saveEverything(true, true, true);
        });
        VisualWorld.reload(script, worldProfile());
        RealClicks.fly(script, NAME);
        script.serverUntil(TAG + "the scene is loaded and the warehouse ready after the rejoin",
                        (server, context) -> SceneItemCensus.isFullyLoaded(server.overworld(), censusBox)
                                && controller(server.overworld(), context.origin()).status() == ControllerStatus.READY,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "CHECK the collect, the order and the output selectors came back", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the crane after the rejoin");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS after the rejoin the first chocolate order is open again and "
                            + "both output selectors are loaded as outputs and listed");
                })
                .camera(COLLECT_VIEW)
                .shot("selectoroutlet-rejoined");
    }

    private boolean carriesSavedCollect(StackerCraneBlockEntity crane) {
        return crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.id().equals(savedCollect)).isPresent() && crane.tank().millibuckets() == savedCollectMb
                && crane.tank().fluid().equals(Optional.of(chocolate()));
    }

    // --- act 6: the alloy line: the funnel pulls the alloy off the drain --------------------------------------------

    private void alloyChapter(VisualScript script) {
        freezeAt(script, Moment.FUNNEL_ALLOY, "the alloy lies on the drain under the belt funnel");
        script.camera(FUNNEL_VIEW)
                .shot("selectoroutlet-funnel-alloy")
                .server(TAG + "CHECK the funnel takes the alloy and the pipe is closed", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    Item pipe = outletFilter(level, dock, PIPE_REL);
                    Item funnel = outletFilter(level, dock, RETURN_FUNNEL);
                    FilteringBehaviour pipeFilter = SelectorOutlet.resolve(level, dock.offset(PIPE_REL)).orElseThrow()
                            .filter();
                    boolean passes = pipeFilter.test(new net.neoforged.neoforge.fluids.FluidStack(
                            ChocolateHallLayout.chocolateFluid(), RUN_MB)) || pipeFilter.test(
                            new net.neoforged.neoforge.fluids.FluidStack(ChocolateHallLayout.milkFluid(), RUN_MB));
                    ProductionOrder<ItemKey, RackPosition> first = order(level, dock, chocolateFirst);
                    if (pipe != AllItems.ANDESITE_ALLOY.get() || funnel != AllItems.ANDESITE_ALLOY.get() || passes
                            || switches.size() != 2 || first.state() != ProductionOrderState.COMPLETE
                            || !selector(level, dock, PIPE_PLATE).createSummary().closed()
                            || selector(level, dock, FUNNEL_PLATE).createSummary().closed())
                        throw new VisualTestException("on the alloy line the pipe reads " + pipe + " (passes fluid: "
                                + passes + "), the funnel " + funnel + ", switches " + switches + ", first order "
                                + first.state());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS on the alloy line (switched only after the first chocolate "
                            + "order completed) the belt funnel and the pipe read the alloy: the funnel takes it off the "
                            + "drain, the pipe passes no fluid and says closed");
                });
    }

    // --- act 7: two hand changes of the funnel's filter, set back -----------------------------------------------------

    private void handChangeChapter(VisualScript script) {
        script.freeze(false)
                .server(TAG + "an iron ingot into the hand; declare the first hand change", (server, context) -> {
                    check();
                    ServerPlayer player = context.serverPlayer(server);
                    player.getInventory().setItem(HOTBAR_IRON, new ItemStack(Items.IRON_INGOT));
                    player.inventoryMenu.broadcastChanges();
                    setBacksBefore = selector(server.overworld(), context.origin(), FUNNEL_PLATE).setBackCount();
                    handAllowance = 1;
                });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_IRON, "an iron ingot",
                stack -> stack.is(Items.IRON_INGOT));
        clickFunnelBox(script, "with an iron ingot");
        awaitSetBack(script, "the iron ingot");
        script.camera(FUNNEL_VIEW)
                .shot("selectoroutlet-set-back")
                .server(TAG + "the selector into the off hand, an empty main hand; declare the second hand change",
                        (server, context) -> {
                            check();
                            ServerPlayer player = context.serverPlayer(server);
                            ItemStack selectors = player.getInventory().getItem(HOTBAR_SELECTORS);
                            if (!selectors.is(WareworksBlocks.RECIPE_SELECTOR.asItem()))
                                throw new VisualTestException("the selector slot holds " + selectors);
                            offHandCount = selectors.getCount();
                            player.setItemInHand(InteractionHand.OFF_HAND, selectors.copy());
                            player.getInventory().setItem(HOTBAR_SELECTORS, ItemStack.EMPTY);
                            player.getInventory().setItem(HOTBAR_IRON, ItemStack.EMPTY);
                            player.inventoryMenu.broadcastChanges();
                            setBacksBefore = selector(server.overworld(), context.origin(), FUNNEL_PLATE)
                                    .setBackCount();
                            handAllowance = 1;
                        });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty main hand", ItemStack::isEmpty);
        script.until(TAG + "the client holds the selector in the off hand", context -> {
            LocalPlayer player = context.minecraft().player;
            return player != null && player.getOffhandItem().is(WareworksBlocks.RECIPE_SELECTOR.asItem())
                    && player.getOffhandItem().getCount() == offHandCount;
        }, SYNC_TIMEOUT_TICKS);
        clickFunnelBox(script, "with an empty main hand and the selector in the off hand");
        awaitSetBack(script, "the empty main hand");
        script.server(TAG + "CHECK the selector stayed in the off hand on the server", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    if (!player.getOffhandItem().is(WareworksBlocks.RECIPE_SELECTOR.asItem())
                            || player.getOffhandItem().getCount() != offHandCount || !player.getMainHandItem().isEmpty())
                        throw new VisualTestException("after the click the hands hold " + player.getMainHandItem()
                                + " and " + player.getOffhandItem());
                })
                .client(TAG + "CHECK the selector stayed in the off hand on the client", context -> {
                    LocalPlayer player = Objects.requireNonNull(context.minecraft().player, "player");
                    if (!player.getOffhandItem().is(WareworksBlocks.RECIPE_SELECTOR.asItem())
                            || player.getOffhandItem().getCount() != offHandCount)
                        throw new VisualTestException("the client's off hand holds " + player.getOffhandItem());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the click with an empty main hand cleared the filter by "
                            + "Create's own hand and was set back; the {} selectors stay in the off hand on the client "
                            + "and the server", offHandCount);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** Waits until the declared hand change was set back: one more set-back counted, the funnel on the line key. */
    private void awaitSetBack(VisualScript script, String what) {
        script.serverUntil(TAG + "wait until the hand change with " + what + " is set back", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    Optional<ItemKey> line = maker(level, dock).selection();
                    return selector(level, dock, FUNNEL_PLATE).setBackCount() == setBacksBefore + 1
                            && line.isPresent() && outletFilter(level, dock, RETURN_FUNNEL) == line.get().getItem();
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the hand change with " + what + " was set back", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    RecipeSelectorBlockEntity funnel = selector(level, dock, FUNNEL_PLATE);
                    if (funnel.setBackCount() != setBacksBefore + 1 || funnelOffTicks != 0)
                        throw new VisualTestException("the funnel selector counts " + funnel.setBackCount()
                                + " set-backs (before " + setBacksBefore + "), the funnel off the line for "
                                + funnelOffTicks + " ticks");
                    int off = funnelOffSeen;
                    handAllowance = 0;
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the hand change with {} was set back to {} at once ({} "
                            + "tick(s) seen off the line), set-backs {} -> {}", what,
                            outletFilter(level, dock, RETURN_FUNNEL), off, setBacksBefore, funnel.setBackCount());
                });
    }

    // --- act 9: all done --------------------------------------------------------------------------------------------

    private void doneChapter(VisualScript script) {
        script.serverUntil(TAG + "wait until all three orders are done and the warehouse is at rest", this::allDone,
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
                    if (funnelSwitches != expected.size() || pipeSwitches != expected.size())
                        throw new VisualTestException("the funnel switched " + funnelSwitches + " and the pipe "
                                + pipeSwitches + " times with the Basin, expected " + expected.size());
                    for (BlockPos plate : List.of(FUNNEL_PLATE, PIPE_PLATE)) {
                        RecipeSelectorBlockEntity selector = selector(level, dock, plate);
                        if (selector.status() != dev.wareworks.content.selector.RecipeSelectorStatus.SET
                                || !selector.selection().equals(Optional.of(chocolateBucketKey())))
                            throw new VisualTestException("the output selector at " + plate + " ends "
                                    + selector.status() + " on " + selector.selection());
                    }
                    LOGGER.info(PREFIX + TAG + "CHECK PASS chocolate, alloy and chocolate complete; the Basin, the "
                            + "funnel and the pipe each went {} -> {} -> {} in the same ticks; each chocolate order "
                            + "credited exactly {} mB", switches.get(0), switches.get(1), switches.get(2), BUCKET_MB);
                });
        openTerminal(script, "the delivered buckets and the alloy", screen -> true);
        script.client(TAG + "park the mouse", context -> ScreenInput.hover(context.minecraft(),
                        new ScreenInput.Point(2, 2)))
                .waitTicks(SETTLE_TICKS)
                .shot("selectoroutlet-done");
        closeScreen(script, "the terminal screen");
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
        funnelSeen = outletFilter(level, dock, RETURN_FUNNEL);
        pipeSeen = outletFilter(level, dock, PIPE_REL);
        if (filterSeen != Items.AIR || funnelSeen != Items.AIR || pipeSeen != Items.AIR)
            throw new VisualTestException("before any order the Basin's filter is " + filterSeen + ", the funnel's "
                    + funnelSeen + " and the pipe's " + pipeSeen);
        idleBefore = true;
        tanksEmptyBefore = true;
        intakeMbBefore = intake(level, dock).buffer().millibuckets();
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {}, filters empty", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /** Every server tick: the rejoin check, the rules, the filters, the landings, the ledger, then the armed moment. */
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
            for (BlockPos plate : List.of(FUNNEL_PLATE, PIPE_PLATE)) {
                RecipeSelectorBlockEntity outlet = WareworksBlockEntityTypes.RECIPE_SELECTOR.getNullable(level,
                        dock.offset(plate));
                if (outlet == null || outlet.role() != SelectorRole.OUTLET || outlet.outletKind().isEmpty())
                    throw new VisualTestException("after the rejoin the output selector at " + plate + " is "
                            + (outlet == null ? "gone" : outlet.role() + " " + outlet.outletKind()));
            }
            if (!station.selectorOutlets().equals(List.of(dock.offset(FUNNEL_PLATE), dock.offset(PIPE_PLATE))))
                throw new VisualTestException("after the rejoin the station lists " + station.selectorOutlets());
            rejoinChecked = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS on the first tick after the rejoin (game time {}) the crane carries "
                    + "the same {} mB of chocolate on collect {}, the order still counts {} mB, both output selectors "
                    + "load as outputs and the station lists them", level.getGameTime(), savedCollectMb, savedCollect,
                    producedAtSave);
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
        boolean basinSwitched = filter != filterSeen;
        if (basinSwitched) {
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

        // The output filters (R11): armed from the first tick with a line and both output selectors listed.
        Item funnelNow = outletFilter(level, dock, RETURN_FUNNEL);
        Item pipeNow = outletFilter(level, dock, PIPE_REL);
        if (!outletsArmed && station.selection().isPresent()
                && station.selectorOutlets().contains(dock.offset(FUNNEL_PLATE))
                && station.selectorOutlets().contains(dock.offset(PIPE_PLATE))) {
            outletsArmed = true;
            LOGGER.info(PREFIX + TAG + "the output filter rule is armed (game time {}): line {}, funnel {}, pipe {}",
                    level.getGameTime(), station.selection().get(), funnelNow, pipeNow);
        }
        if (outletsArmed) {
            Item key = station.selection().map(ItemKey::getItem).orElseThrow(() -> new VisualTestException(
                    "the station lost its line: " + station.selectorMode()));
            if (filter != key)
                throw new VisualTestException("the Basin's filter " + filter + " is not the station's line " + key);
            if (outletChanged("funnel", funnelSeen, funnelNow, key, basinSwitched))
                funnelSwitches++;
            if (outletChanged("pipe", pipeSeen, pipeNow, key, basinSwitched))
                pipeSwitches++;
            if (pipeNow != key)
                throw new VisualTestException("at the end of game time " + level.getGameTime() + " the pipe reads "
                        + pipeNow + ", the line is " + key);
            if (funnelNow != key) {
                if (handAllowance <= 0 || funnelOffTicks >= 1)
                    throw new VisualTestException("at the end of game time " + level.getGameTime() + " the funnel "
                            + "reads " + funnelNow + ", the line is " + key + " (declared hand changes "
                            + handAllowance + ", ticks off " + funnelOffTicks + ")");
                funnelOffTicks++;
                funnelOffSeen++;
            } else if (funnelOffTicks > 0) {
                funnelOffTicks = 0;
                handAllowance--;
            }
        }
        funnelSeen = funnelNow;
        pipeSeen = pipeNow;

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
        int intakeMb = intake(level, dock).buffer().millibuckets();
        boolean intakeRose = intakeMb > intakeMbBefore;
        intakeMbBefore = intakeMb;
        Moment moment = armed;
        if (moment != Moment.NONE && reachedMoment(moment, level, dock, crane, filter, funnelNow, pipeNow, intakeRose,
                phase, now - phaseSince)) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): phase {}, crane tank {} mB, intake {} mB, {} "
                    + "recipes, {} alloys, landed {} mB", moment, now, phase, crane.tank().millibuckets(), intakeMb,
                    recipes, alloys, landed);
        }
    }

    /**
     * R11: whether an output's filter went from one line key to the next in this tick, which must be a tick the Basin's
     * filter changed in too. A change back to the key after a hand change, or a stale output rewritten without a switch
     * (D4 (d)), is no switch; a change away from the key is checked at the end of the tick.
     */
    private boolean outletChanged(String what, Item seen, Item now, Item key, boolean basinSwitched) {
        if (now == seen || now != key)
            return false;
        if (basinSwitched)
            return true;
        if (seen != Items.AIR && seen == filterBefore(key))
            throw new VisualTestException("the " + what + "'s filter went from the line " + seen + " to " + now
                    + " in a tick the Basin's filter did not change");
        return false;
    }

    /** The line before {@code key} in the order of this run's switches, or {@code null}. */
    @Nullable
    private Item filterBefore(Item key) {
        int index = switches.lastIndexOf(key);
        return index > 0 ? switches.get(index - 1) : null;
    }

    private static boolean reachedMoment(Moment moment, ServerLevel level, BlockPos dock,
            StackerCraneBlockEntity crane, Item filter, Item funnel, Item pipe, boolean intakeRose, CranePhase phase,
            long inPhase) {
        Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
        return switch (moment) {
            case PIPE_CHOCOLATE -> filter == chocolateBucket() && pipe == chocolateBucket()
                    && funnel == chocolateBucket() && intakeRose;
            case COLLECT -> job.filter(running -> running.type() == JobType.TANK_COLLECT && running.picked())
                    .isPresent() && crane.tank().fluid().equals(Optional.of(chocolate()))
                    && crane.tank().millibuckets() > 0 && phase == CranePhase.TRAVEL_TO_TARGET && inPhase >= 1;
            case FUNNEL_ALLOY -> filter == AllItems.ANDESITE_ALLOY.get() && funnel == AllItems.ANDESITE_ALLOY.get()
                    && level.getBlockEntity(dock.offset(DRAIN)) instanceof ItemDrainBlockEntity drain
                    && drain.getHeldItemStack().is(AllItems.ANDESITE_ALLOY.get());
            case NONE -> false;
        };
    }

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
                || landed != (long) CHOCOLATE_ORDERS * BUCKET_MB || producedTotal() != landed || !outletsArmed
                || handAllowance != 0)
            throw new VisualTestException("the run ends with " + recipes + " recipes (expected " + expectedRecipes
                    + "), " + alloys + " alloys, " + filledBuckets + " filled buckets, " + landed + " mB landed, "
                    + producedSeen + " produced, output rule armed " + outletsArmed + ", open hand changes "
                    + handAllowance);
        LOGGER.info(PREFIX + TAG + "CHECK PASS over {} server ticks: {} mixer recipes made {} mB of chocolate from as "
                + "much milk and {} andesite alloy, the crane landed {} mB from Intake C and the two bound fluid orders "
                + "counted exactly that, {} buckets filled, the Basin went {}, the funnel and the pipe switched {} and "
                + "{} times with it and read the line at the end of every armed tick ({} tick(s) off after a declared "
                + "hand change); census exact on every tick", running.ticks(), recipes, PER_RECIPE_MB * recipes, alloys,
                landed, filledBuckets, switches, funnelSwitches, pipeSwitches, funnelOffSeen);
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
     * This world's own blocks: the drain line's x-run in front of Intake C becomes a Smart Fluid Pipe along x (it joins
     * the plain pipe east of it and the intake west of it, as the plain pipe did), an andesite funnel stands on the
     * floor, and both plate cells are checked: free, no block the hall builds, no Basin beside them (R11, R5).
     */
    private static void buildOutlets(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!PIPES_C.contains(PIPE_REL) || !level.getBlockState(dock.offset(PIPE_REL)).is(AllBlocks.FLUID_PIPE.get()))
            throw new VisualTestException("the hall has no plain pipe at " + PIPE_REL + ": "
                    + level.getBlockState(dock.offset(PIPE_REL)));
        level.setBlockAndUpdate(dock.offset(PIPE_REL), AllBlocks.SMART_FLUID_PIPE.getDefaultState()
                .setValue(SmartFluidPipeBlock.FACE, AttachFace.FLOOR)
                .setValue(SmartFluidPipeBlock.FACING, Direction.EAST));
        if (!SelectorOutlet.resolve(level, dock.offset(PIPE_REL)).map(SelectorOutlet::kind)
                .equals(Optional.of(SelectorOutlet.Kind.SMART_PIPE)))
            throw new VisualTestException("the Smart Fluid Pipe is no output: " + level.getBlockState(
                    dock.offset(PIPE_REL)));
        if (!SelectorOutlet.resolve(level, dock.offset(RETURN_FUNNEL)).map(SelectorOutlet::kind)
                .equals(Optional.of(SelectorOutlet.Kind.FUNNEL)))
            throw new VisualTestException("the belt funnel on the drain is no brass output: " + level.getBlockState(
                    dock.offset(RETURN_FUNNEL)));
        if (!level.getBlockState(dock.offset(ANDESITE_FUNNEL)).isAir()
                || !level.getBlockState(dock.offset(ANDESITE_FUNNEL.above())).isAir())
            throw new VisualTestException("the andesite funnel's cell is taken: " + level.getBlockState(
                    dock.offset(ANDESITE_FUNNEL)));
        level.setBlockAndUpdate(dock.offset(ANDESITE_FUNNEL), AllBlocks.ANDESITE_FUNNEL.getDefaultState()
                .setValue(AbstractDirectionalFunnelBlock.FACING, Direction.UP));
        List<BlockPos> taken = hallPositions(dock);
        for (BlockPos plate : List.of(FUNNEL_PLATE, PIPE_PLATE, ANDESITE_FUNNEL.above())) {
            BlockPos pos = dock.offset(plate);
            if (taken.contains(pos) || !level.getBlockState(pos).isAir())
                throw new VisualTestException("the plate cell " + plate + " is taken: " + level.getBlockState(pos));
            if (SelectorOutlet.besideABasin(level, pos))
                throw new VisualTestException("the plate cell " + plate + " stands beside a Basin");
        }
        LOGGER.info(PREFIX + TAG + "CHECK PASS the plate cells {} and {} are free, no block of the hall and beside no "
                + "Basin; the Smart Fluid Pipe and the brass belt funnel are outputs", FUNNEL_PLATE, PIPE_PLATE);
    }

    /** Every block position the hall and {@code selectorfluid}'s item return build, the scenario's own included. */
    private static List<BlockPos> hallPositions(BlockPos dock) {
        List<BlockPos> relative = new ArrayList<>(List.of(ChocolateHallLayout.MAKER_REL, ChocolateHallLayout.MAKER_PILLAR,
                ChocolateHallLayout.FEED_FUNNEL, BASIN, BURNER, MIXER, ChocolateHallLayout.MIXER_COG,
                ChocolateHallLayout.MIXER_MOTOR, ChocolateHallLayout.MAKER_PUMP, ChocolateHallLayout.MAKER_PUMP_COG,
                ChocolateHallLayout.MAKER_PUMP_MOTOR, DRAIN, ChocolateHallLayout.PUMP_C, INTAKE_C_REL,
                ChocolateHallLayout.COG_C, ChocolateHallLayout.MOTOR_C, ChocolateHallLayout.PRESS_STATION_REL,
                ChocolateHallLayout.PRESS_PILLAR, ChocolateHallLayout.PRESS_BASIN, ChocolateHallLayout.PRESS,
                ChocolateHallLayout.PRESS_MOTOR, ChocolateHallLayout.PRESS_INPUT_REL, ChocolateHallLayout.PRESS_PUMP,
                ChocolateHallLayout.PRESS_PUMP_COG, ChocolateHallLayout.PRESS_PUMP_MOTOR, INPUT_R_REL, RETURN_FUNNEL,
                SELECTOR_REL, PIPE_REL, ANDESITE_FUNNEL));
        relative.addAll(ChocolateHallLayout.MAKER_PIPES);
        relative.addAll(PIPES_C);
        relative.addAll(ChocolateHallLayout.PRESS_PIPES);
        List<BlockPos> positions = new ArrayList<>();
        for (BlockPos pos : relative)
            positions.add(dock.offset(pos));
        var layout = layout(dock);
        for (RackPosition rack : List.of(ChocolateHallLayout.EMPTIES, ChocolateHallLayout.MILK_BAY, CHOCOLATE_BAY,
                ChocolateHallLayout.TERMINAL, ChocolateHallLayout.SUGAR_STORE, ChocolateHallLayout.COCOA_STORE,
                ALLOY_STORE)) {
            positions.add(layout.rackPos(rack));
            positions.add(ChocolateHallLayout.chestOf(layout, rack));
        }
        for (int n = 0; n <= ChocolateHallLayout.RAILS; n++)
            positions.add(dock.relative(AISLE, n));
        positions.add(dock.relative(AISLE.getOpposite()));
        positions.add(dock.below());
        return positions;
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
        // Linking marks the whole stack; the machine selector and both output selectors take one each.
        player.getInventory().setItem(HOTBAR_SELECTORS, WareworksBlocks.RECIPE_SELECTOR.asStack(SELECTORS));
        player.getInventory().setItem(HOTBAR_CAKE, AllItems.CREATIVE_BLAZE_CAKE.asStack());
        player.getInventory().selected = HOTBAR_CAKE;
        player.inventoryMenu.broadcastChanges();
    }

    // --- lookups ---------------------------------------------------------------------------------------------------

    private static ItemKey alloy() {
        return ItemKey.of(AllItems.ANDESITE_ALLOY.get());
    }

    private static RecipeSelectorBlockEntity selector(ServerLevel level, BlockPos dock, BlockPos relative) {
        RecipeSelectorBlockEntity selector = WareworksBlockEntityTypes.RECIPE_SELECTOR.getNullable(level,
                dock.offset(relative));
        if (selector == null)
            throw new VisualTestException("no Recipe Selector at " + dock.offset(relative) + ": "
                    + level.getBlockState(dock.offset(relative)));
        return selector;
    }

    /** What the funnel's or the pipe's filter names now, on the server. */
    private static Item outletFilter(ServerLevel level, BlockPos dock, BlockPos relative) {
        return SelectorOutlet.resolve(level, dock.offset(relative)).map(outlet -> outlet.currentFilter().getItem())
                .orElseThrow(() -> new VisualTestException("no brass funnel or Smart Fluid Pipe at " + relative + ": "
                        + level.getBlockState(dock.offset(relative))));
    }

    /** What the funnel's or the pipe's filter names on the client. */
    private static ItemStack clientFilter(VisualContext context, BlockPos relative) {
        ClientLevel level = Objects.requireNonNull(context.minecraft().level, "level");
        FilteringBehaviour filter = BlockEntityBehaviour.get(level, context.origin().offset(relative),
                FilteringBehaviour.TYPE);
        if (filter == null)
            throw new VisualTestException("the client has no filter at " + relative);
        return filter.getFilter();
    }

    /** An output selector's goggle summary as the client has it. */
    private static RecipeSelectorGoggleSummary clientSummary(VisualContext context, BlockPos plate) {
        ClientLevel level = Objects.requireNonNull(context.minecraft().level, "level");
        if (!(level.getBlockEntity(context.origin().offset(plate)) instanceof RecipeSelectorBlockEntity selector))
            throw new VisualTestException("the client has no Recipe Selector at " + plate);
        return selector.summary();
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
