package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity.CreativeSmartFluidTank;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.kinetics.transmission.GearshiftBlock;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlock;
import com.simibubi.create.content.processing.basin.BasinBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import com.simibubi.create.content.redstone.diodes.BrassDiodeBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;

import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.content.controller.AisleAssignment;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionGoggleSummary;
import dev.wareworks.content.station.StationGoggleSummary;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "fluidworld" (issue #77, ADR-094): a <b>playable test world</b> for the owner, kept like the showcase, in
 * which milk becomes chocolate through the Fluid Intake and the Fluid Output with no bucket anywhere.
 * <p>
 * It uses {@link VisualWorldProfile#playable} (creative, vanilla interaction ranges) and ends with
 * {@link VisualWorld#saveAndQuit}; the world stays in {@code run/visual/saves/}{@value #WORLD_FOLDER} and the world
 * list shows {@value #LEVEL_NAME}. Copy it into {@code run/saves} to open it with {@code runClient}.
 * <p>
 * What it builds, with the dock as the origin and the aisle running north ({@value #RAILS} rails, a second dock facing
 * back at the far end, so two cranes with a Crane Fluid Tank each serve one warehouse):
 * <ul>
 *   <li><b>Supply</b>: a Creative Fluid Tank of milk, a Mechanical Pump into <b>Fluid Intake A</b>; the pump's motor
 *       runs through a clutch with a lever on top (lever on: no milk).</li>
 *   <li><b>Mixer chain</b>: <b>Fluid Output B</b> (filter milk, {@value #MILK_PULSE_MB} mB per pulse, a Crane Fluid
 *       Tank fitted as its stock) is pulsed by a Pulse Timer behind a lever (lever on: paused); its pump on B's back
 *       face draws only B's released tank into a Basin under a Mechanical Mixer. The Blaze Burner under the Basin is
 *       made creative by a <b>real click</b> with a creative blaze cake ({@code BlazeBurnerBlockEntity#applyCreativeFuel}
 *       is protected, so the item's own interaction is the only way): from a captured blaze's smouldering state one
 *       click gives {@code KINDLED} (the cake skips {@code FADING}), which heats Create's {@code mixing/chocolate}
 *       (sugar, cocoa beans and 250 mB milk into 250 mB chocolate). An extracting brass funnel above the Basin drops
 *       sugar and cocoa from a chest. The Basin's spout pours the chocolate into an Item Drain beside it, and a pump
 *       draws the drain into <b>Fluid Intake C</b>.</li>
 *   <li><b>Casting end</b>: <b>Fluid Output D</b> (filter chocolate, {@value #CHOCOLATE_PULSE_MB} mB per pulse) with a
 *       Pulse Timer behind a lever and a pump into a Create Fluid Tank.</li>
 *   <li>A copper bay each for milk and chocolate (empty at first), a warehouse terminal, a storage chest each of sugar
 *       and cocoa beans, a chest of starter items at the spawn point and English signs at every part.</li>
 *   <li><b>Chocolate press</b> (left wall): a Warehouse Production station at rack (7, level 2) whose pattern is one
 *       fluid cell of {@value #PER_BAR_MB} mB of chocolate making one Bar of Chocolate. A crane pours the chocolate into
 *       the station's tank (tank route, ADR-093); a pump on the station's back face and four pipes carry it into a
 *       Basin under a Mechanical Press (Create's {@code compacting/chocolate}, no heat), and the Basin's spout drops
 *       the bars into a Warehouse Input below it, which stores them. The player orders bars at the terminal.</li>
 * </ul>
 * <b>Deviation from the plan (Create's own rule):</b> the plan drew the Basin's chocolate "through a pump and pipe"
 * straight out of the Basin. A pump on a Basin drains its <i>input</i> tanks too ({@code BasinBlockEntity}'s
 * {@code CombinedTankWrapper} of output and input tanks, both open for extraction), so it would pull the milk out
 * before the mixer used it and send milk into the chocolate intake. The Basin therefore pours through its spout into an
 * Item Drain ({@code BasinBlock#canOutputTo} needs a block that takes items from a belt below the spout, and the drain
 * is filled with Create's {@code forceFill}), and the pump draws only that drain, which only ever holds chocolate.
 * <p>
 * Before it saves the world, it proves the chain: at least {@value #PROOF_MB} mB of chocolate reach D's end tank, and
 * on <b>every</b> server tick ({@link ServerTickWatch}) the milk and the chocolate add up: the milk that entered Fluid
 * Intake A (its buffer's rise plus what a crane pumped out of it in that tick) equals the milk now stored anywhere in
 * the scene plus 250 mB per recipe the mixer ran, and the chocolate in the scene (plus the Basin's spout buffer, which
 * no capability shows) equals 250 mB per recipe; a recipe is one sugar and one cocoa bean less in the scene, and no
 * other item ever changes. No crane job is a {@code FILL}, and no crane's head ever holds anything but bars of
 * chocolate. Then D's timer is paused with its lever until D owes nothing and the bay holds {@value #PROOF_MB} mB,
 * {@value #BAR_ORDER} Bars of Chocolate are ordered with real clicks at the terminal screen (the screen must answer
 * with its "producing" line), and the ledger goes on: the chocolate also counts {@value #PER_BAR_MB} mB per bar pressed,
 * and the bars in the scene (the press Basin's hidden {@code Overflow} included) are the bars pressed. Once the
 * {@value #BAR_ORDER} bars are stored, D's lever is turned back. A broken chain fails the run instead of being handed
 * over. Grep {@code fluidworld: CHAIN PROVEN}.
 */
public final class FluidWorldShowcaseScenario implements VisualScenario {
    public static final String NAME = "fluidworld";
    /** Save folder under {@code run/visual/saves}; copied to {@code run/saves} to open it with {@code runClient}. */
    public static final String WORLD_FOLDER = "wareworks_fluid_world";
    /** The name the world list shows. */
    public static final String LEVEL_NAME = "Wareworks Fluid World";
    private static final String TAG = NAME + ": ";

    private static final Direction AISLE = Direction.NORTH;
    private static final int RAILS = 10;
    private static final int CRANE_RPM = 128;
    private static final int PUMP_RPM = 128;
    private static final int MIXER_RPM = 256;
    private static final int MILK_PULSE_MB = 250;
    private static final int CHOCOLATE_PULSE_MB = 1000;
    /** Ticks between two pulses of B's timer and of D's timer. */
    private static final int MILK_TIMER_TICKS = 40;
    /** Slower than the mixer makes chocolate, so the bay fills for the press over time. */
    private static final int CHOCOLATE_TIMER_TICKS = 400;
    private static final int PER_RECIPE_MB = 250;
    private static final int PROOF_MB = 1000;
    private static final int FEED_STACKS = 4;
    private static final int STOCK_ITEMS = 128;
    private static final int PER_BAR_MB = 250;
    private static final int BAR_ORDER = 4;
    private static final String CHOCOLATE_ID = "create:chocolate";

    // Rack positions; relative block positions below: the right rack wall is x = 1, position n at z = -n, level at y.
    private static final RackPosition INTAKE_A = RackPosition.of(2, 0, Side.RIGHT);
    private static final RackPosition OUTPUT_B = RackPosition.of(5, 0, Side.RIGHT);
    private static final RackPosition INTAKE_C = RackPosition.of(6, 0, Side.RIGHT);
    private static final RackPosition OUTPUT_D = RackPosition.of(8, 0, Side.RIGHT);
    private static final RackPosition MILK_BAY = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition CHOCOLATE_BAY = RackPosition.of(4, 0, Side.LEFT);
    private static final RackPosition TERMINAL = RackPosition.of(6, 0, Side.LEFT);
    private static final RackPosition SUGAR_STORE = RackPosition.of(8, 0, Side.LEFT);
    private static final RackPosition COCOA_STORE = RackPosition.of(9, 0, Side.LEFT);
    private static final RackPosition PRESS_STATION = RackPosition.of(7, 2, Side.LEFT);
    private static final RackPosition PRESS_INPUT = RackPosition.of(5, 0, Side.LEFT);

    /** The second dock, facing back south from just past the last rail. */
    private static final BlockPos MEMBER_DOCK = new BlockPos(0, 0, -(RAILS + 1));

    // Supply: creative tank -> pipe -> pump -> Fluid Intake A; motor -> clutch (lever on top) -> cog -> pump.
    private static final BlockPos INTAKE_A_REL = new BlockPos(1, 0, -2);
    private static final BlockPos PUMP_A = new BlockPos(2, 0, -2);
    private static final BlockPos PIPE_A = new BlockPos(3, 0, -2);
    private static final BlockPos CREATIVE_TANK = new BlockPos(4, 0, -2);
    private static final BlockPos COG_A = new BlockPos(2, 0, -1);
    private static final BlockPos CLUTCH = new BlockPos(3, 0, -1);
    private static final BlockPos MOTOR_A = new BlockPos(4, 0, -1);
    private static final BlockPos SUPPLY_LEVER = new BlockPos(3, 1, -1);

    // Mixer chain: lever -> pulse timer -> Fluid Output B -> pump -> pipes -> Basin (burner below, funnel and mixer
    // above) -> spout -> Item Drain -> pump -> pipe -> Fluid Intake C.
    private static final BlockPos LEVER_B = new BlockPos(1, 0, -3);
    private static final BlockPos TIMER_B = new BlockPos(1, 0, -4);
    private static final BlockPos OUTPUT_B_REL = new BlockPos(1, 0, -5);
    private static final BlockPos PUMP_B = new BlockPos(2, 0, -5);
    private static final List<BlockPos> PIPES_B = List.of(new BlockPos(3, 0, -5), new BlockPos(3, 1, -5));
    private static final BlockPos COG_B = new BlockPos(2, 0, -4);
    private static final BlockPos MOTOR_B = new BlockPos(3, 0, -4);
    private static final BlockPos BASIN = new BlockPos(4, 1, -5);
    private static final BlockPos BURNER = new BlockPos(4, 0, -5);
    private static final BlockPos FEED_FUNNEL = new BlockPos(4, 2, -5);
    private static final BlockPos FEED_CHEST = new BlockPos(5, 2, -5);
    private static final BlockPos MIXER = new BlockPos(4, 3, -5);
    private static final BlockPos MIXER_COG = new BlockPos(4, 3, -4);
    private static final BlockPos MIXER_MOTOR = new BlockPos(4, 2, -4);
    /** Below the block north of the Basin: the spout's target ({@code BasinBlock#canOutputTo}). */
    private static final BlockPos DRAIN = new BlockPos(4, 0, -6);
    private static final BlockPos INTAKE_C_REL = new BlockPos(1, 0, -6);
    private static final BlockPos PIPE_C = new BlockPos(2, 0, -6);
    private static final BlockPos PUMP_C = new BlockPos(3, 0, -6);
    private static final BlockPos COG_C = new BlockPos(3, 0, -7);
    private static final BlockPos MOTOR_C = new BlockPos(4, 0, -7);

    // Casting end: lever -> pulse timer -> Fluid Output D -> pump -> pipe -> Create Fluid Tank.
    private static final BlockPos OUTPUT_D_REL = new BlockPos(1, 0, -8);
    private static final BlockPos PUMP_D = new BlockPos(2, 0, -8);
    private static final BlockPos PIPE_D = new BlockPos(3, 0, -8);
    private static final BlockPos END_TANK = new BlockPos(4, 0, -8);
    private static final BlockPos COG_D = new BlockPos(2, 0, -9);
    private static final BlockPos MOTOR_D = new BlockPos(3, 0, -9);
    private static final BlockPos TIMER_D = new BlockPos(1, 0, -9);
    private static final BlockPos LEVER_D = new BlockPos(1, 0, -10);

    // Chocolate press (left wall, x = -1, back faces west): station over a casing pillar, pump on its back face, pipes
    // into the Basin's west side, the press two blocks above the Basin, the Basin's spout south into the Input below.
    private static final BlockPos PRESS_STATION_REL = new BlockPos(-1, 2, -7);
    private static final BlockPos PRESS_PILLAR = new BlockPos(-1, 0, -7);
    private static final BlockPos PRESS_BASIN = new BlockPos(-1, 1, -6);
    private static final BlockPos PRESS = new BlockPos(-1, 3, -6);
    private static final BlockPos PRESS_MOTOR = new BlockPos(-1, 3, -5);
    private static final BlockPos PRESS_INPUT_REL = new BlockPos(-1, 0, -5);
    private static final BlockPos PRESS_PUMP = new BlockPos(-2, 2, -7);
    private static final BlockPos PRESS_PUMP_COG = new BlockPos(-2, 2, -6);
    private static final BlockPos PRESS_PUMP_MOTOR = new BlockPos(-3, 2, -6);
    private static final List<BlockPos> PRESS_PIPES = List.of(new BlockPos(-3, 2, -7), new BlockPos(-3, 1, -7),
            new BlockPos(-3, 1, -6), new BlockPos(-2, 1, -6));
    private static final int PRESS_RPM = 128;

    private static final BlockPos STARTER_CHEST = new BlockPos(-1, 0, 4);

    private static final int CLEAR_MARGIN = 6;
    private static final int CLEAR_HEIGHT = 8;
    private static final long RUN_TIMEOUT_MILLIS = 20L * 60L * 1000L;
    private static final int SCENE_READY_TIMEOUT_TICKS = 2400;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int CHAIN_TIMEOUT_TICKS = 18000;
    private static final int PROGRESS_LOG_TICKS = 400;
    private static final int SETTLE_TICKS = 10;
    private static final int HOTBAR_CAKE = 0;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int ORDER_TIMEOUT_TICKS = 12000;

    private static final double EYE_HEIGHT = 1.62;
    /** The world spawn and its view: south-west of the controller, looking up the aisle at the machines. */
    private static final CameraView SPAWN = CameraView.of("spawn", -2.5, EYE_HEIGHT, 5.5, 1.5, 0.8, -5.0);
    private static final CameraView HALL = CameraView.of("hall", 7.5, 6.5, 3.5, 1.0, 0.5, -5.5);
    private static final CameraView SUPPLY = CameraView.of("supply", 7.5, 2.6, 1.5, 2.5, 0.5, -2.0);
    private static final CameraView MIXER_VIEW = CameraView.of("mixer", 8.5, 3.6, -2.5, 3.5, 1.4, -5.5);
    private static final CameraView CASTING = CameraView.of("casting", 7.5, 2.6, -11.5, 2.5, 0.5, -8.0);
    private static final CameraView ALONG = CameraView.of("aisle", 0.5, 3.2, 2.5, 0.5, 0.8, -9.0);
    private static final CameraView BAYS = CameraView.of("bays", -6.5, 2.6, -1.0, -1.5, 0.5, -5.0);
    private static final CameraView PRESS_VIEW = CameraView.of("press", -4.8, 4.4, -9.8, -1.5, 2.0, -6.3);

    /** One label in the world: where it stands, which way its text faces and its lines. */
    private record Label(BlockPos pos, Direction facing, List<String> lines) {
    }

    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    private boolean creativeFilled;
    private int readyPolls;
    private int chainPolls;

    // The ledger (server thread).
    private Map<ItemKey, Long> baseItems = Map.of();
    private long baseSugar;
    private long baseCocoa;
    private long creativeMilk;
    private long baseMilk;
    private long baseChocolate;
    private long milkIn;
    private long recipes;
    private long barsPressed;
    private int lastBufferA;
    private final int[] lastCraneMb = new int[2];
    private final Set<UUID> collectJobs = new HashSet<>();
    private final Set<UUID> deliverJobs = new HashSet<>();
    private final Set<UUID> reclaimJobs = new HashSet<>();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, LEVEL_NAME, GameType.CREATIVE);
    }

    @Override
    public void setup(VisualScript script) {
        script.client(TAG + "give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fluidworld run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the aisle, the bays, the stations and the player's machines", this::buildScene)
                .server(TAG + "label the parts and fill the starter chest", FluidWorldShowcaseScenario::placeLabels)
                .serverUntil(TAG + "wait until the warehouse knows both cranes and every member",
                        this::sceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fit both cranes' tanks, set the outputs and the pulse timers", this::configure)
                .server(TAG + "the player holds a creative blaze cake", FluidWorldShowcaseScenario::equipPlayer);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CAKE, "the creative blaze cake",
                stack -> stack.is(AllItems.CREATIVE_BLAZE_CAKE.get()));
        RealClicks.rightClick(script, NAME, RealClicks.click("the Blaze Burner with the creative blaze cake", BURNER,
                Direction.SOUTH, new Vec3(0.0, 1.6, 1.6)));
        script.serverUntil(TAG + "wait until the burner is creative and kindled",
                        (server, context) -> heat(server.overworld(), context.origin()) == HeatLevel.KINDLED,
                        SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK one real click with the cake made the burner creative", (server, context) -> {
                    BlazeBurnerBlockEntity burner = burner(server.overworld(), context.origin());
                    if (!burner.isCreative())
                        throw new VisualTestException("the burner is kindled but not creative");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS one real click with a creative blaze cake turned the "
                            + "smouldering burner into a creative one at {} (the cake skips FADING)",
                            heat(server.overworld(), context.origin()));
                })
                .server(TAG + "take the baseline and start the per-tick ledger", this::startLedger)
                .serverUntil(TAG + "wait until at least " + PROOF_MB + " mB of chocolate reached D's end tank",
                        this::chainDelivered, CHAIN_TIMEOUT_TICKS);
        pressChapter(script);
        script.server(TAG + "stop the ledger and prove the chain", this::finishLedger)
                .server(TAG + "place the player and the world spawn", FluidWorldShowcaseScenario::placePlayer)
                .waitTicks(SETTLE_TICKS);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        if (pass == VisualPass.FLYWHEEL) {
            for (CameraView view : List.of(SPAWN, HALL, SUPPLY, MIXER_VIEW, CASTING, ALONG, BAYS, PRESS_VIEW))
                script.shotFrom(view, NAME);
            return;
        }
        // Last pass: one shot with Flywheel off; then the saved world is opened again the way a player opens it, and
        // the chain must go on making chocolate there before the player is put back and the world saved for good.
        script.shotFrom(SPAWN, NAME);
        int[] before = {0};
        script.server(TAG + "land the player at the spawn point", FluidWorldShowcaseScenario::landPlayer)
                .waitTicks(SETTLE_TICKS)
                .server(TAG + "note D's end tank before the save, quit and rejoin", (server, context) -> before[0] =
                        fluidAt(server.overworld(), context.origin().offset(END_TANK), chocolateFluid()));
        VisualWorld.reload(script, worldProfile());
        script.serverUntil(TAG + "wait until the reopened world delivers more chocolate into D's end tank",
                        (server, context) -> fluidAt(server.overworld(), context.origin().offset(END_TANK),
                                chocolateFluid()) > before[0], CHAIN_TIMEOUT_TICKS)
                .server(TAG + "CHECK the reopened world runs the whole chain", (server, context) -> {
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    WarehouseControllerBlockEntity controller = controller(level, dock);
                    if (controller == null || controller.status() != ControllerStatus.READY
                            || controller.craneCount() != 2 || !crane(level, dock).hasTank()
                            || !crane(level, dock.offset(MEMBER_DOCK)).hasTank()
                            || heat(level, dock) != HeatLevel.KINDLED || !burner(level, dock).isCreative()
                            || !output(level, dock, OUTPUT_B_REL).stockFitted())
                        throw new VisualTestException("the reopened world lost part of the chain");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the saved world opens again: two tank cranes, a creative "
                            + "burner, B's stock tank, and D's end tank went from {} to {} mB of chocolate", before[0],
                            fluidAt(level, dock.offset(END_TANK), chocolateFluid()));
                })
                .server(TAG + "land the player at the spawn point again", FluidWorldShowcaseScenario::landPlayer)
                .waitTicks(SETTLE_TICKS);
        VisualWorld.saveAndQuit(script);
    }

    @Override
    public String status(VisualContext context) {
        return String.format(Locale.ROOT, "world=%s rails=%d recipes=%d bars=%d milkIn=%d collect=%d deliver=%d "
                + "reclaim=%d", WORLD_FOLDER, RAILS, recipes, barsPressed, milkIn, collectJobs.size(),
                deliverJobs.size(), reclaimJobs.size());
    }

    // --- build (server thread) -----------------------------------------------------------------------------------

    private void placeMotors(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos column = new BlockPos(0, level.getMinBuildHeight(), 0);
        if (!level.isLoaded(column))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos dock = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(dock);
        origin = dock;
        censusBox = AABB.encapsulatingFullBlocks(dock.offset(-4, -3, 3), dock.offset(7, 6, -(RAILS + 4)));
        for (BlockPos pos : BlockPos.betweenClosed(dock.offset(-CLEAR_MARGIN, 0, CLEAR_MARGIN),
                dock.offset(CLEAR_MARGIN + 2, CLEAR_HEIGHT, -(RAILS + CLEAR_MARGIN))))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        motorAt(level, dock.below(), Direction.UP);
        motorAt(level, dock.offset(MEMBER_DOCK).below(), Direction.UP);
        motorAt(level, dock.offset(MOTOR_A), Direction.WEST);
        motorAt(level, dock.offset(MOTOR_B), Direction.WEST);
        motorAt(level, dock.offset(MOTOR_C), Direction.WEST);
        motorAt(level, dock.offset(MOTOR_D), Direction.WEST);
        motorAt(level, dock.offset(MIXER_MOTOR), Direction.UP);
        motorAt(level, dock.offset(PRESS_MOTOR), Direction.NORTH);
        motorAt(level, dock.offset(PRESS_PUMP_MOTOR), Direction.EAST);
    }

    private static void motorAt(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING,
                facing));
    }

    private void buildScene(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        motor(level, dock.below()).generatedSpeed.setValue(CRANE_RPM);
        motor(level, dock.offset(MEMBER_DOCK).below()).generatedSpeed.setValue(CRANE_RPM);
        for (BlockPos pump : List.of(MOTOR_A, MOTOR_B, MOTOR_C, MOTOR_D))
            motor(level, dock.offset(pump)).generatedSpeed.setValue(PUMP_RPM);
        motor(level, dock.offset(MIXER_MOTOR)).generatedSpeed.setValue(MIXER_RPM);
        motor(level, dock.offset(PRESS_MOTOR)).generatedSpeed.setValue(PRESS_RPM);
        motor(level, dock.offset(PRESS_PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);

        // The warehouse: a dock with its controller, the rails, and a second dock facing back at the far end.
        level.setBlockAndUpdate(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int n = 1; n <= RAILS; n++)
            level.setBlockAndUpdate(dock.relative(AISLE, n), WarehouseRailBlock.along(AISLE.getAxis()));
        level.setBlockAndUpdate(dock.offset(MEMBER_DOCK), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE.getOpposite()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));

        BranchLayout layout = layout(dock);
        requireAt(layout.rackPos(INTAKE_A), dock.offset(INTAKE_A_REL), "intake A");
        requireAt(layout.rackPos(OUTPUT_B), dock.offset(OUTPUT_B_REL), "output B");
        requireAt(layout.rackPos(INTAKE_C), dock.offset(INTAKE_C_REL), "intake C");
        requireAt(layout.rackPos(OUTPUT_D), dock.offset(OUTPUT_D_REL), "output D");
        for (RackPosition rack : List.of(MILK_BAY, CHOCOLATE_BAY))
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, layout.sideDirection(rack.side())));
        if (!bay(level, dock, MILK_BAY).setStoreFilter(new ItemStack(Items.MILK_BUCKET))
                || !bay(level, dock, CHOCOLATE_BAY).setStoreFilter(new ItemStack(chocolateBucket())))
            throw new VisualTestException("a bay refused its store filter");
        level.setBlockAndUpdate(layout.rackPos(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, inward(layout, TERMINAL)));
        placeStorage(level, layout, SUGAR_STORE, new ItemStack(Items.SUGAR, STOCK_ITEMS));
        placeStorage(level, layout, COCOA_STORE, new ItemStack(Items.COCOA_BEANS, STOCK_ITEMS));
        level.setBlockAndUpdate(layout.rackPos(INTAKE_A), WareworksBlocks.FLUID_INTAKE.getDefaultState()
                .setValue(FluidIntakeBlock.FACING, inward(layout, INTAKE_A)));
        level.setBlockAndUpdate(layout.rackPos(INTAKE_C), WareworksBlocks.FLUID_INTAKE.getDefaultState()
                .setValue(FluidIntakeBlock.FACING, inward(layout, INTAKE_C)));
        level.setBlockAndUpdate(layout.rackPos(OUTPUT_B), WareworksBlocks.FLUID_OUTPUT.getDefaultState()
                .setValue(FluidOutputBlock.FACING, inward(layout, OUTPUT_B)));
        level.setBlockAndUpdate(layout.rackPos(OUTPUT_D), WareworksBlocks.FLUID_OUTPUT.getDefaultState()
                .setValue(FluidOutputBlock.FACING, inward(layout, OUTPUT_D)));

        // The two pulse timers, each behind its lever (a pulse timer pulses while its input is off).
        lever(level, dock.offset(LEVER_B), Direction.EAST);
        lever(level, dock.offset(LEVER_D), Direction.EAST);
        // A diode takes its input from FACING and gives its output to FACING's opposite.
        level.setBlockAndUpdate(dock.offset(TIMER_B), AllBlocks.PULSE_TIMER.getDefaultState()
                .setValue(BrassDiodeBlock.FACING, towards(TIMER_B, LEVER_B)));
        level.setBlockAndUpdate(dock.offset(TIMER_D), AllBlocks.PULSE_TIMER.getDefaultState()
                .setValue(BrassDiodeBlock.FACING, towards(TIMER_D, LEVER_D)));

        // Supply: the creative tank, the pump into intake A, the clutch with its lever.
        level.setBlockAndUpdate(dock.offset(CREATIVE_TANK), AllBlocks.CREATIVE_FLUID_TANK.getDefaultState());
        level.setBlockAndUpdate(dock.offset(PUMP_A), pump(Direction.WEST));
        placePipes(level, dock, PUMP_A, List.of(PIPE_A), CREATIVE_TANK);
        level.setBlockAndUpdate(dock.offset(CLUTCH), AllBlocks.CLUTCH.getDefaultState()
                .setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X).setValue(GearshiftBlock.POWERED, false));
        level.setBlockAndUpdate(dock.offset(SUPPLY_LEVER), Blocks.LEVER.defaultBlockState()
                .setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.FACING, Direction.EAST)
                .setValue(LeverBlock.POWERED, false));
        level.setBlockAndUpdate(dock.offset(COG_A), cog(Direction.Axis.X));

        // Mixer chain: B's pump into the Basin, burner, funnel with its feed chest, mixer, drain, pump into intake C.
        level.setBlockAndUpdate(dock.offset(BURNER), AllBlocks.BLAZE_BURNER.getDefaultState()
                .setValue(BlazeBurnerBlock.HEAT_LEVEL, HeatLevel.SMOULDERING));
        level.setBlockAndUpdate(dock.offset(BASIN), AllBlocks.BASIN.getDefaultState()
                .setValue(BasinBlock.FACING, Direction.NORTH));
        level.setBlockAndUpdate(dock.offset(DRAIN), AllBlocks.ITEM_DRAIN.getDefaultState());
        level.setBlockAndUpdate(dock.offset(FEED_CHEST), Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.EAST));
        for (int i = 0; i < FEED_STACKS; i++) {
            insertAll(level, dock.offset(FEED_CHEST), new ItemStack(Items.SUGAR, 64));
            insertAll(level, dock.offset(FEED_CHEST), new ItemStack(Items.COCOA_BEANS, 64));
        }
        // The funnel faces away from the chest it is fixed to; what it takes out drops into the Basin below it.
        level.setBlockAndUpdate(dock.offset(FEED_FUNNEL), AllBlocks.BRASS_FUNNEL.getDefaultState()
                .setValue(AbstractDirectionalFunnelBlock.FACING, Direction.WEST).setValue(FunnelBlock.EXTRACTING, true));
        level.setBlockAndUpdate(dock.offset(MIXER), AllBlocks.MECHANICAL_MIXER.getDefaultState());
        level.setBlockAndUpdate(dock.offset(MIXER_COG), cog(Direction.Axis.Y));
        level.setBlockAndUpdate(dock.offset(PUMP_B), pump(Direction.EAST));
        placePipes(level, dock, PUMP_B, PIPES_B, BASIN);
        level.setBlockAndUpdate(dock.offset(COG_B), cog(Direction.Axis.X));
        level.setBlockAndUpdate(dock.offset(PUMP_C), pump(Direction.WEST));
        placePipes(level, dock, PUMP_C, List.of(PIPE_C), INTAKE_C_REL);
        level.setBlockAndUpdate(dock.offset(COG_C), cog(Direction.Axis.X));

        // Casting end: D's pump into an empty Create Fluid Tank.
        level.setBlockAndUpdate(dock.offset(END_TANK), AllBlocks.FLUID_TANK.getDefaultState());
        level.setBlockAndUpdate(dock.offset(PUMP_D), pump(Direction.EAST));
        placePipes(level, dock, PUMP_D, List.of(PIPE_D), END_TANK);
        level.setBlockAndUpdate(dock.offset(COG_D), cog(Direction.Axis.X));

        // Chocolate press: the station, the Basin under the press, the Input under the Basin's spout, the pump line.
        requireAt(layout.rackPos(PRESS_STATION), dock.offset(PRESS_STATION_REL), "the press station");
        requireAt(layout.rackPos(PRESS_INPUT), dock.offset(PRESS_INPUT_REL), "the press input");
        level.setBlockAndUpdate(dock.offset(PRESS_PILLAR), AllBlocks.ANDESITE_CASING.getDefaultState());
        level.setBlockAndUpdate(layout.rackPos(PRESS_STATION), WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, inward(layout, PRESS_STATION)));
        level.setBlockAndUpdate(layout.rackPos(PRESS_INPUT), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, inward(layout, PRESS_INPUT)));
        level.setBlockAndUpdate(dock.offset(PRESS_BASIN), AllBlocks.BASIN.getDefaultState()
                .setValue(BasinBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(dock.offset(PRESS), AllBlocks.MECHANICAL_PRESS.getDefaultState()
                .setValue(MechanicalPressBlock.HORIZONTAL_FACING, Direction.NORTH));
        level.setBlockAndUpdate(dock.offset(PRESS_PUMP), pump(Direction.WEST));
        placePipes(level, dock, PRESS_PUMP, PRESS_PIPES, PRESS_BASIN);
        // Last, as in cranetank: the pump starts with everything in place.
        level.setBlockAndUpdate(dock.offset(PRESS_PUMP_COG), cog(Direction.Axis.X));
    }

    private static BlockState pump(Direction facing) {
        return AllBlocks.MECHANICAL_PUMP.getDefaultState().setValue(BlockStateProperties.FACING, facing);
    }

    private static BlockState cog(Direction.Axis axis) {
        return AllBlocks.COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS, axis);
    }

    private static void lever(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR)
                .setValue(LeverBlock.FACING, facing).setValue(LeverBlock.POWERED, false));
    }

    /** A storage location: a chest behind the rack wall holding {@code stock}, a warehouse interface facing it. */
    private static void placeStorage(ServerLevel level, BranchLayout layout, RackPosition rack, ItemStack stock) {
        Direction outward = layout.sideDirection(rack.side());
        BlockPos chest = layout.rackPos(rack).relative(outward);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,
                outward.getOpposite()));
        level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, outward));
        insertAll(level, chest, stock);
    }

    private static void insertAll(ServerLevel level, BlockPos pos, ItemStack stack) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null)
            throw new VisualTestException("no inventory at " + pos);
        ItemStack rest = ItemHandlerHelper.insertItem(handler, stack, false);
        if (!rest.isEmpty())
            throw new VisualTestException("the inventory at " + pos + " did not take " + rest);
    }

    /**
     * The pipes from {@code from} to {@code to}, each with exactly the two connections of its path: a pipe placed beside
     * one neighbour keeps an open end that pours the fluid away (see fluidpattern).
     */
    private static void placePipes(ServerLevel level, BlockPos dock, BlockPos from, List<BlockPos> pipes, BlockPos to) {
        BlockPos previous = from;
        for (int i = 0; i < pipes.size(); i++) {
            BlockPos pipe = pipes.get(i);
            BlockPos next = i + 1 < pipes.size() ? pipes.get(i + 1) : to;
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
            throw new VisualTestException(what + " would stand at " + actual + ", the machines expect " + expected);
    }

    private static void placeLabels(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        List<Label> labels = List.of(
                new Label(new BlockPos(6, 0, -1), Direction.EAST, List.of("Milk supply", "Creative tank", "Lever on clutch:",
                        "on = no milk")),
                new Label(new BlockPos(6, 0, -2), Direction.EAST, List.of("Fluid Intake A", "takes the milk", "from the pipe",
                        "into storage")),
                new Label(new BlockPos(6, 0, -3), Direction.EAST, List.of("B's lever:", "on = timer", "paused", "")),
                new Label(new BlockPos(6, 0, -4), Direction.EAST, List.of("Fluid Output B", "milk, 250 mB", "per pulse, stock",
                        "tank fitted")),
                new Label(new BlockPos(6, 0, -5), Direction.EAST, List.of("Mixer: sugar +", "cocoa + milk", "= chocolate",
                        "(creative heat)")),
                new Label(new BlockPos(6, 0, -6), Direction.EAST, List.of("Fluid Intake C", "chocolate from", "the Basin's",
                        "Item Drain")),
                new Label(new BlockPos(6, 0, -8), Direction.EAST, List.of("Fluid Output D", "chocolate,", "1000 mB per pulse",
                        "into the tank")),
                new Label(new BlockPos(6, 0, -10), Direction.EAST, List.of("D's lever:", "on = timer", "paused", "")),
                new Label(new BlockPos(-3, 0, -2), Direction.WEST, List.of("Milk bay", "", "", "")),
                new Label(new BlockPos(-3, 0, -4), Direction.WEST, List.of("Chocolate bay", "", "", "")),
                new Label(new BlockPos(-3, 0, -6), Direction.WEST, List.of("Warehouse", "terminal:", "Order Bar of",
                        "Chocolate here")),
                new Label(new BlockPos(-3, 0, -7), Direction.WEST, List.of("Chocolate press:", "250 mB chocolate",
                        "-> 1 bar", "")),
                new Label(new BlockPos(-3, 0, -8), Direction.WEST, List.of("Sugar and", "cocoa beans", "in storage", "")),
                new Label(new BlockPos(-2, 0, 4), Direction.SOUTH, List.of("Wareworks", "Fluid World", "Starter chest",
                        "to the right")));
        for (Label label : labels)
            placeSign(level, dock, label);

        BlockPos chest = dock.offset(STARTER_CHEST);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        for (ItemStack stack : List.of(AllItems.GOGGLES.asStack(), AllItems.WRENCH.asStack(),
                WareworksItems.CRANE_FLUID_TANK.asStack(), new ItemStack(WareworksBlocks.FLUID_INTAKE.get()),
                new ItemStack(WareworksBlocks.FLUID_OUTPUT.get()), new ItemStack(Items.MILK_BUCKET),
                new ItemStack(chocolateBucket()), new ItemStack(Items.SUGAR, 64), new ItemStack(Items.COCOA_BEANS, 64),
                AllItems.CREATIVE_BLAZE_CAKE.asStack()))
            insertAll(level, chest, stack);
    }

    /**
     * A standing sign whose text faces {@code label.facing()} (rotation segment 0 is a sign read from the south); it must
     * never replace a machine block.
     */
    private static void placeSign(ServerLevel level, BlockPos dock, Label label) {
        BlockPos pos = dock.offset(label.pos());
        BlockState replaced = level.getBlockState(pos);
        if (!replaced.isAir())
            throw new VisualTestException("the label " + label.lines() + " at " + pos + " would replace " + replaced);
        level.setBlockAndUpdate(pos, Blocks.OAK_SIGN.defaultBlockState()
                .setValue(StandingSignBlock.ROTATION, RotationSegment.convertToSegment(label.facing())));
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign))
            throw new VisualTestException("no sign block entity at " + pos);
        SignText text = new SignText();
        for (int line = 0; line < label.lines().size(); line++)
            text = text.setMessage(line, Component.literal(label.lines().get(line)));
        sign.setText(text, true);
    }

    /**
     * Both cranes are members of the warehouse, the four fluid stations and the stock are known, and the creative tank
     * holds milk (filled once its block entity is the controller of its own one-block tank).
     */
    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!creativeFilled) {
            CreativeFluidTankBlockEntity tank = AllBlockEntityTypes.CREATIVE_FLUID_TANK.getNullable(level,
                    dock.offset(CREATIVE_TANK));
            FluidTankBlockEntity controllerTank = tank == null ? null : tank.getControllerBE();
            if (controllerTank == null)
                return false;
            if (!(controllerTank.getTankInventory() instanceof CreativeSmartFluidTank creative))
                throw new VisualTestException("the creative tank has no creative inventory");
            creative.setContainedFluid(new FluidStack(milkFluid(), 1000));
            creativeFilled = true;
        }
        WarehouseControllerBlockEntity controller = controller(level, dock);
        StackerCraneBlockEntity one = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        StackerCraneBlockEntity two = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level,
                dock.offset(MEMBER_DOCK));
        if (controller == null || one == null || two == null)
            return false;
        List<String> missing = new ArrayList<>();
        if (controller.status() != ControllerStatus.READY)
            missing.add("status=" + controller.status());
        if (controller.isMembershipDirty() || controller.pendingSnapshotCount() != 0)
            missing.add("membership dirty or snapshots pending");
        if (controller.craneCount() != 2 || !two.isMember() || !two.isControllerLinked() || !one.isControllerLinked())
            missing.add("cranes=" + controller.craneCount() + " two member=" + two.isMember());
        if (controller.fluidInputStations().size() != 2 || controller.fluidOutputStations().size() != 2)
            missing.add("fluid stations in=" + controller.fluidInputStations().size() + " out="
                    + controller.fluidOutputStations().size());
        if (controller.stockIndex().count(ItemKey.of(Items.SUGAR)) != STOCK_ITEMS
                || controller.stockIndex().count(ItemKey.of(Items.COCOA_BEANS)) != STOCK_ITEMS)
            missing.add("sugar and cocoa not indexed");
        if (missing.isEmpty())
            return true;
        if (++readyPolls % 100 == 0)
            LOGGER.info(PREFIX + TAG + "still waiting for the scene: {}", missing);
        return false;
    }

    /**
     * Both cranes get a Crane Fluid Tank; B filters milk, orders 250 mB per pulse and has a stock tank; D filters
     * chocolate at 1000 mB per pulse; the timers pulse every {@value #MILK_TIMER_TICKS} and
     * {@value #CHOCOLATE_TIMER_TICKS} ticks.
     */
    private void configure(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        for (BlockPos pos : List.of(dock, dock.offset(MEMBER_DOCK))) {
            StackerCraneBlockEntity crane = crane(level, pos);
            crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
            if (!crane.hasTank())
                throw new VisualTestException("the crane at " + pos + " took no tank");
        }
        FluidOutputBlockEntity b = output(level, dock, OUTPUT_B_REL);
        b.filterBehaviour().setFilter(new ItemStack(Items.MILK_BUCKET));
        b.amountBehaviour().setValue(MILK_PULSE_MB);
        b.fitTank(WareworksItems.CRANE_FLUID_TANK.asStack(), null);
        FluidOutputBlockEntity d = output(level, dock, OUTPUT_D_REL);
        d.filterBehaviour().setFilter(new ItemStack(chocolateBucket()));
        d.amountBehaviour().setValue(CHOCOLATE_PULSE_MB);
        if (!b.filterFluid().equals(Optional.of(FluidKey.of(milkFluid()))) || b.amountMb() != MILK_PULSE_MB
                || !b.stockFitted() || !d.filterFluid().equals(Optional.of(chocolate()))
                || d.amountMb() != CHOCOLATE_PULSE_MB)
            throw new VisualTestException("the outputs are B " + b.filterFluid() + "/" + b.amountMb() + "/stock "
                    + b.stockFitted() + " and D " + d.filterFluid() + "/" + d.amountMb());
        WarehouseProductionBlockEntity station = pressStation(level, dock);
        if (station.editFluidCell(0, 0, CHOCOLATE_ID, PER_BAR_MB) != WarehouseProductionBlockEntity.EditOutcome.CHANGED
                || !station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, bar(), 1))
            throw new VisualTestException("the press station refused its pattern");
        if (station.activePatterns().size() != 1 || !station.activePatterns().getFirst().fluids()
                .equals(List.of(new FluidCell(CHOCOLATE_ID, PER_BAR_MB))))
            throw new VisualTestException("the press station plans with " + station.activePatterns());
        LOGGER.info(PREFIX + TAG + "CHECK PASS the press station's pattern: {} mB of chocolate -> 1 Bar of Chocolate",
                PER_BAR_MB);
        timer(level, dock.offset(TIMER_B)).setValue(MILK_TIMER_TICKS);
        timer(level, dock.offset(TIMER_D)).setValue(CHOCOLATE_TIMER_TICKS);
        LOGGER.info(PREFIX + TAG + "both cranes have a Crane Fluid Tank; B: milk, {} mB per pulse, stock tank fitted, "
                + "timer {} ticks; D: chocolate, {} mB per pulse, timer {} ticks", MILK_PULSE_MB, MILK_TIMER_TICKS,
                CHOCOLATE_PULSE_MB, CHOCOLATE_TIMER_TICKS);
    }

    private static ScrollValueBehaviour timer(ServerLevel level, BlockPos pos) {
        ScrollValueBehaviour behaviour = BlockEntityBehaviour.get(level, pos, ScrollValueBehaviour.TYPE);
        if (behaviour == null)
            throw new VisualTestException("the pulse timer at " + pos + " has no interval");
        return behaviour;
    }

    private static void equipPlayer(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        // In the air: a creative player standing on the ground stops flying at once on the client.
        BlockPos above = context.origin().above(4);
        player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5, player.getYRot(),
                player.getXRot());
        setFlying(player, true);
        player.getInventory().clearContent();
        player.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack());
        player.getInventory().setItem(HOTBAR_CAKE, AllItems.CREATIVE_BLAZE_CAKE.asStack());
        player.inventoryMenu.broadcastChanges();
    }

    // --- the ledger ----------------------------------------------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        IFluidHandler creative = level.getCapability(Capabilities.FluidHandler.BLOCK, dock.offset(CREATIVE_TANK), null);
        if (creative == null || creative.getTanks() != 1 || creative.getFluidInTank(0).getFluid() != milkFluid())
            throw new VisualTestException("the creative tank holds no milk");
        creativeMilk = creative.getFluidInTank(0).getAmount();
        baseItems = SceneItemCensus.take(level, censusBox);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, baseItems);
        baseSugar = baseItems.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        baseCocoa = baseItems.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        baseMilk = fluid.getOrDefault(FluidKey.of(milkFluid()), 0L) - creativeMilk;
        baseChocolate = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        lastBufferA = intake(level, dock, INTAKE_A_REL).buffer().millibuckets();
        lastCraneMb[0] = crane(level, dock).tank().millibuckets();
        lastCraneMb[1] = crane(level, dock.offset(MEMBER_DOCK)).tank().millibuckets();
        milkIn = 0;
        recipes = 0;
        LOGGER.info(PREFIX + TAG + "baseline: items {}, fluid {} (the creative tank shows {} mB of milk), milk in the "
                + "scene {} mB, chocolate {} mB", SceneItemCensus.describe(baseItems),
                SceneFluidCensus.describe(fluid), creativeMilk, baseMilk, baseChocolate);
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Every server tick: the cranes run no {@code FILL} and hold no item; the milk that entered intake A this tick is
     * its buffer's rise plus what a crane collecting milk pumped out of it; then the item census differs from the
     * baseline only by as many sugar as cocoa beans used (one per recipe), and the milk and the chocolate add up.
     */
    private void tick(MinecraftServer server) {
        if (!ledgerOn)
            return;
        ServerLevel level = server.overworld();
        BlockPos dock = origin;
        if (dock == null || !SceneItemCensus.isFullyLoaded(level, censusBox))
            return;
        FluidKey milk = FluidKey.of(milkFluid());
        int drainedAtA = 0;
        List<StackerCraneBlockEntity> cranes = List.of(crane(level, dock), crane(level, dock.offset(MEMBER_DOCK)));
        for (int i = 0; i < cranes.size(); i++) {
            StackerCraneBlockEntity crane = cranes.get(i);
            Optional<TransportJob<ItemKey, RackPosition>> job = crane.currentJob();
            job.ifPresent(running -> {
                switch (running.type()) {
                    case FILL -> throw new VisualTestException("crane " + crane.craneNumber() + " has a FILL job: "
                            + running);
                    case TANK_COLLECT -> collectJobs.add(running.id());
                    case TANK_DELIVER -> deliverJobs.add(running.id());
                    case TANK_RECLAIM -> reclaimJobs.add(running.id());
                    default -> {
                    }
                }
            });
            if (crane.heldItems().entries().stream().anyMatch(entry -> !entry.key().equals(bar())))
                throw new VisualTestException("crane " + crane.craneNumber() + "'s head holds "
                        + crane.heldItems().entries());
            int mb = crane.tank().millibuckets();
            boolean collectsMilk = job.map(TransportJob::type).filter(JobType.TANK_COLLECT::equals).isPresent()
                    && crane.tank().fluid().equals(Optional.of(milk));
            if (collectsMilk && mb > lastCraneMb[i])
                drainedAtA += mb - lastCraneMb[i];
            lastCraneMb[i] = mb;
        }
        int bufferA = intake(level, dock, INTAKE_A_REL).buffer().millibuckets();
        int inflow = bufferA - lastBufferA + drainedAtA;
        if (inflow < 0)
            throw new VisualTestException("milk left intake A without a crane: its buffer went from " + lastBufferA
                    + " to " + bufferA + " mB while the cranes pumped " + drainedAtA + " mB out");
        lastBufferA = bufferA;
        milkIn += inflow;

        Map<ItemKey, Long> items = SceneItemCensus.plusAll(SceneItemCensus.take(level, censusBox),
                pressOverflow(level, dock));
        long bars = items.getOrDefault(bar(), 0L);
        if (bars < barsPressed)
            throw new VisualTestException("bars of chocolate left the scene: " + bars + " after " + barsPressed
                    + " pressed");
        barsPressed = bars;
        long usedSugar = baseSugar - items.getOrDefault(ItemKey.of(Items.SUGAR), 0L);
        long usedCocoa = baseCocoa - items.getOrDefault(ItemKey.of(Items.COCOA_BEANS), 0L);
        if (usedSugar != usedCocoa || usedSugar < recipes)
            throw new VisualTestException("the scene used " + usedSugar + " sugar and " + usedCocoa
                    + " cocoa beans (after " + recipes + " recipes)");
        Map<ItemKey, Long> expected = SceneItemCensus.plus(SceneItemCensus.plus(SceneItemCensus.plus(baseItems,
                ItemKey.of(Items.SUGAR), -usedSugar), ItemKey.of(Items.COCOA_BEANS), -usedSugar), bar(), bars);
        if (!items.equals(expected))
            throw new VisualTestException("items changed beyond the recipes: " + SceneItemCensus.describe(items)
                    + ", the ledger says " + SceneItemCensus.describe(expected));
        recipes = usedSugar;

        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        for (FluidKey key : fluid.keySet())
            if (!key.equals(milk) && !key.equals(chocolate()))
                throw new VisualTestException("a fluid neither milk nor chocolate is in the scene: "
                        + SceneFluidCensus.describe(fluid));
        long milkNow = fluid.getOrDefault(milk, 0L) - creativeMilk;
        long chocolateNow = fluid.getOrDefault(chocolate(), 0L) + overflowChocolate(level, dock);
        long made = PER_RECIPE_MB * recipes;
        if (milkNow - baseMilk + made != milkIn)
            throw new VisualTestException("milk does not add up: " + milkIn + " mB entered intake A, the scene "
                    + "holds " + milkNow + " mB (from " + baseMilk + ") and " + recipes + " recipes used " + made
                    + " mB");
        if (chocolateNow - baseChocolate + PER_BAR_MB * barsPressed != made)
            throw new VisualTestException("chocolate does not add up: the scene holds " + chocolateNow + " mB (from "
                    + baseChocolate + ") after " + recipes + " recipes made " + made + " mB and " + barsPressed
                    + " bars were pressed");
    }

    /** What the Basin poured out and its spout still holds: Create keeps it in a buffer no capability shows. */
    private static long overflowChocolate(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(BASIN)) instanceof BasinBlockEntity basin))
            throw new VisualTestException("the Basin is gone");
        long total = 0;
        for (Tag tag : basin.saveWithoutMetadata(level.registryAccess()).getList("FluidOverflow",
                Tag.TAG_COMPOUND)) {
            FluidStack stack = FluidStack.parseOptional(level.registryAccess(), (CompoundTag) tag);
            if (stack.isEmpty())
                continue;
            if (!FluidKey.of(stack).equals(chocolate()))
                throw new VisualTestException("the Basin's spout holds " + stack.getAmount() + " mB of "
                        + FluidKey.of(stack));
            total += stack.getAmount();
        }
        return total;
    }

    /** What the press Basin has made and not yet dropped: a buffer no item capability shows (as in cranetank). */
    private static List<ItemStack> pressOverflow(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(PRESS_BASIN)) instanceof BasinBlockEntity basin))
            throw new VisualTestException("the press Basin is gone");
        List<ItemStack> stacks = new ArrayList<>();
        for (Tag tag : basin.saveWithoutMetadata(level.registryAccess()).getList("Overflow", Tag.TAG_COMPOUND))
            stacks.add(ItemStack.parseOptional(level.registryAccess(), (CompoundTag) tag));
        return stacks;
    }

    // --- the chocolate press, ordered at the terminal --------------------------------------------------------------

    /**
     * D's timer paused, the bay given time to hold enough chocolate, {@value #BAR_ORDER} bars ordered with real clicks
     * at the terminal screen, the bars stored, D's timer running again. The ledger runs on every tick throughout.
     */
    private void pressChapter(VisualScript script) {
        String[] seen = {"nothing"};
        script.server(TAG + "pause D's timer with its lever", (server, context) -> pullLever(server.overworld(),
                        context.origin().offset(LEVER_D), true))
                .serverUntil(TAG + "wait until D owes nothing and the chocolate bay holds " + PROOF_MB + " mB",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            return output(level, context.origin(), OUTPUT_D_REL).pendingMb() == 0
                                    && bay(level, context.origin(), CHOCOLATE_BAY).millibuckets() >= PROOF_MB;
                        }, CHAIN_TIMEOUT_TICKS)
                .server(TAG + "CHECK the press station reads ready in its goggles", (server, context) ->
                        requirePressReady(server.overworld(), context.origin()))
                .server(TAG + "open the terminal screen", (server, context) -> {
                    if (!terminal(server.overworld(), context.origin()).openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the terminal screen could not be opened");
                })
                .until(TAG + "wait until the terminal offers the Bar of Chocolate",
                        context -> context.minecraft().screen instanceof WarehouseTerminalScreen terminal
                                && terminal.hasStock() && terminal.entry(bar()).isPresent(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "scroll the requested amount to " + BAR_ORDER,
                        context -> TerminalOrder.scrollAmount(context, NAME, BAR_ORDER))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "click the Bar of Chocolate cell",
                        context -> TerminalOrder.clickCell(context, NAME, bar()));
        ArmVisualScenario.untilOrFail(script, TAG + "the terminal says the bars are being produced", context -> {
            Optional<Component> line = TerminalOrder.terminalScreen(context).feedbackLine();
            line.ifPresent(shown -> seen[0] = shown.getString());
            return line.filter(shown -> TerminalOrder.isProducingSentence(shown.getString(), BAR_ORDER)).isPresent();
        }, SCREEN_TIMEOUT_TICKS, context -> "the terminal said '" + seen[0] + "', not the producing sentence for "
                + BAR_ORDER + " bars");
        script.client(TAG + "CHECK the terminal's answer", context -> LOGGER.info(PREFIX + TAG
                        + "CHECK PASS the terminal answered '{}'", seen[0]))
                .client(TAG + "close the terminal screen", context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null)
                        player.closeContainer();
                })
                .until(TAG + "wait until the terminal screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until " + BAR_ORDER + " bars of chocolate are stored", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    WarehouseControllerBlockEntity controller = controller(level, context.origin());
                    return controller != null && controller.stockIndex().count(bar()) == BAR_ORDER
                            && !controller.productionOrders().isEmpty() && controller.productionOrders().stream()
                                    .allMatch(order -> order.state() == ProductionOrderState.COMPLETE);
                }, ORDER_TIMEOUT_TICKS)
                .server(TAG + "CHECK the bars are stored and D's timer runs again", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    if (barsPressed != BAR_ORDER)
                        throw new VisualTestException(barsPressed + " bars were pressed, " + BAR_ORDER + " ordered");
                    pullLever(level, context.origin().offset(LEVER_D), false);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS {} bars of chocolate pressed on order and stored; the "
                            + "chocolate bay still holds {} mB; D's lever is off again", barsPressed,
                            bay(level, context.origin(), CHOCOLATE_BAY).millibuckets());
                });
    }

    /**
     * What a player reads through goggles at the press station before the order: assigned to the aisle, one complete
     * pattern with a fluid cell, nothing refused, no pattern without a result, no safety stop, no order yet.
     */
    private static void requirePressReady(ServerLevel level, BlockPos dock) {
        WarehouseProductionBlockEntity station = pressStation(level, dock);
        station.onGoggleObserved();
        StationGoggleSummary base = station.summary();
        ProductionGoggleSummary production = station.productionSummary();
        if (base.assignment().state() != AisleAssignment.State.ASSIGNED || production.patterns() != 1
                || production.fluidPatterns() != 1 || production.noResultPatterns() != 0
                || production.refusedPatterns() != 0 || production.anyStopped() || production.openOrders() != 0)
            throw new VisualTestException("the press station does not read ready: " + base.assignment() + ", "
                    + production);
        LOGGER.info(PREFIX + TAG + "CHECK PASS the press station reads ready in its goggles: {} at {}, {} "
                + "pattern with a fluid cell, nothing refused, no safety stop", base.assignment().state(),
                base.assignment().address().map(Object::toString).orElse("-"), production.patterns());
    }

    private static void pullLever(ServerLevel level, BlockPos pos, boolean powered) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof LeverBlock lever))
            throw new VisualTestException("no lever at " + pos + ": " + state);
        if (state.getValue(LeverBlock.POWERED) != powered)
            lever.pull(state, level, pos, null);
        if (level.getBlockState(pos).getValue(LeverBlock.POWERED) != powered)
            throw new VisualTestException("the lever at " + pos + " did not switch");
    }

    private boolean chainDelivered(MinecraftServer server, VisualContext context) {
        check();
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        int delivered = fluidAt(level, dock.offset(END_TANK), chocolateFluid());
        if (++chainPolls % PROGRESS_LOG_TICKS == 0)
            LOGGER.info(PREFIX + TAG + "chain: {} recipes, milk in {} mB, milk bay {} mB, chocolate bay {} mB, intake "
                    + "A {} mB, intake C {} mB, B released {} stock {} pending {}, D released {} pending {}, end tank "
                    + "{} mB, trips collect {} deliver {} reclaim {}", recipes, milkIn,
                    bay(level, dock, MILK_BAY).millibuckets(), bay(level, dock, CHOCOLATE_BAY).millibuckets(),
                    intake(level, dock, INTAKE_A_REL).buffer().millibuckets(),
                    intake(level, dock, INTAKE_C_REL).buffer().millibuckets(),
                    output(level, dock, OUTPUT_B_REL).released().millibuckets(),
                    output(level, dock, OUTPUT_B_REL).stock().millibuckets(),
                    output(level, dock, OUTPUT_B_REL).pendingMb(),
                    output(level, dock, OUTPUT_D_REL).released().millibuckets(),
                    output(level, dock, OUTPUT_D_REL).pendingMb(), delivered, collectJobs.size(),
                    deliverJobs.size(), reclaimJobs.size());
        return delivered >= PROOF_MB;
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
        int delivered = fluidAt(level, dock.offset(END_TANK), chocolateFluid());
        if (delivered < PROOF_MB || recipes < PROOF_MB / PER_RECIPE_MB || collectJobs.isEmpty()
                || deliverJobs.isEmpty())
            throw new VisualTestException("the chain delivered " + delivered + " mB after " + recipes + " recipes, "
                    + collectJobs.size() + " collect and " + deliverJobs.size() + " delivery trips");
        long milkStored = SceneFluidCensus.take(level, censusBox).getOrDefault(FluidKey.of(milkFluid()), 0L)
                - creativeMilk;
        if (barsPressed != BAR_ORDER || controller(level, dock).stockIndex().count(bar()) != BAR_ORDER)
            throw new VisualTestException(barsPressed + " bars pressed, " + BAR_ORDER + " ordered");
        LOGGER.info(PREFIX + TAG + "CHAIN PROVEN over {} server ticks: milk in {} mB = milk stored {} mB (from {}) + "
                + "used {} mB by {} mixer recipes; chocolate made {} mB = stored, delivered and pressed (chocolate bay "
                + "{} mB, end tank {} mB, {} mB into bars); {} bars of chocolate pressed on order; {} collect, {} "
                + "delivery and {} reclaim trips by two cranes; no FILL job, nothing but bars in a crane's head, every "
                + "other item unchanged on every tick", running.ticks(), milkIn, milkStored, baseMilk,
                PER_RECIPE_MB * recipes, recipes, PER_RECIPE_MB * recipes,
                bay(level, dock, CHOCOLATE_BAY).millibuckets(), delivered, PER_BAR_MB * barsPressed, barsPressed,
                collectJobs.size(), deliverJobs.size(), reclaimJobs.size());
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
    }

    // --- player and spawn ----------------------------------------------------------------------------------------

    /** The player at the spawn point, flying for the camera tour; the world spawn is set there too. */
    private static void placePlayer(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        ServerPlayer player = context.serverPlayer(server);
        player.getInventory().clearContent();
        player.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack());
        player.getInventory().setItem(0, AllItems.WRENCH.asStack());
        player.inventoryMenu.broadcastChanges();
        CameraView.Placement spawn = SPAWN.placement(context.origin(), player.getEyeHeight());
        player.teleportTo(level, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
        level.setDefaultSpawnPos(BlockPos.containing(spawn.x(), spawn.y(), spawn.z()), spawn.yaw());
        setFlying(player, true);
        LOGGER.info(PREFIX + TAG + "world spawn at {} {} {} (yaw {})", spawn.x(), spawn.y(), spawn.z(), spawn.yaw());
    }

    /** Back to the spawn point, standing rather than flying, so the saved player is what a visitor gets. */
    private static void landPlayer(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        ServerPlayer player = context.serverPlayer(server);
        CameraView.Placement spawn = SPAWN.placement(context.origin(), player.getEyeHeight());
        player.teleportTo(level, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
        setFlying(player, false);
    }

    private static void setFlying(ServerPlayer player, boolean flying) {
        player.getAbilities().flying = flying;
        player.onUpdateAbilities();
    }

    // --- positions and block entities ----------------------------------------------------------------------------

    /** Milk, looked up late: Create enables NeoForge's milk fluid while the mod is constructed. */
    private static Fluid milkFluid() {
        return NeoForgeMod.MILK.get();
    }

    private static Fluid chocolateFluid() {
        return AllFluids.CHOCOLATE.get().getSource();
    }

    private static FluidKey chocolate() {
        return FluidKey.of(chocolateFluid());
    }

    private static Item chocolateBucket() {
        return chocolateFluid().getBucket();
    }

    /** Looked up late: the scenario class loads while the mods are constructed. */
    private static ItemKey bar() {
        return ItemKey.of(AllItems.BAR_OF_CHOCOLATE.get());
    }

    private static WarehouseProductionBlockEntity pressStation(ServerLevel level, BlockPos dock) {
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.getNullable(level,
                dock.offset(PRESS_STATION_REL));
        if (station == null)
            throw new VisualTestException("the press station is missing");
        return station;
    }

    private static WarehouseTerminalBlockEntity terminal(ServerLevel level, BlockPos dock) {
        WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(level,
                layout(dock).rackPos(TERMINAL));
        if (terminal == null)
            throw new VisualTestException("the terminal is missing");
        return terminal;
    }

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static Direction inward(BranchLayout layout, RackPosition rack) {
        return layout.sideDirection(rack.side()).getOpposite();
    }

    @Nullable
    private static WarehouseControllerBlockEntity controller(ServerLevel level, BlockPos dock) {
        return WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level, dock.relative(AISLE.getOpposite()));
    }

    private static StackerCraneBlockEntity crane(ServerLevel level, BlockPos pos) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, pos);
        if (crane == null)
            throw new VisualTestException("the dock at " + pos + " is missing");
        return crane;
    }

    private static FluidIntakeBlockEntity intake(ServerLevel level, BlockPos dock, BlockPos relative) {
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(level,
                dock.offset(relative));
        if (intake == null)
            throw new VisualTestException("the fluid intake at " + relative + " is missing");
        return intake;
    }

    private static FluidOutputBlockEntity output(ServerLevel level, BlockPos dock, BlockPos relative) {
        FluidOutputBlockEntity output = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(level,
                dock.offset(relative));
        if (output == null)
            throw new VisualTestException("the fluid output at " + relative + " is missing");
        return output;
    }

    private static FluidBayBlockEntity bay(ServerLevel level, BlockPos dock, RackPosition rack) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(rack));
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + rack + " is missing");
        return bay;
    }

    private static BlazeBurnerBlockEntity burner(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(BURNER)) instanceof BlazeBurnerBlockEntity burner))
            throw new VisualTestException("the Blaze Burner is missing");
        return burner;
    }

    private static HeatLevel heat(ServerLevel level, BlockPos dock) {
        BlockState state = level.getBlockState(dock.offset(BURNER));
        if (!state.hasProperty(BlazeBurnerBlock.HEAT_LEVEL))
            throw new VisualTestException("the Blaze Burner is gone: " + state);
        return state.getValue(BlazeBurnerBlock.HEAT_LEVEL);
    }

    private static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos pos) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, pos);
        if (motor == null)
            throw new VisualTestException("the creative motor at " + pos + " is missing");
        return motor;
    }

    /** Millibuckets of {@code fluid} in the tanks of the block at {@code pos}, read without draining. */
    private static int fluidAt(ServerLevel level, BlockPos pos, Fluid fluid) {
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
        int total = 0;
        if (handler != null)
            for (int tank = 0; tank < handler.getTanks(); tank++)
                if (handler.getFluidInTank(tank).getFluid() == fluid)
                    total += handler.getFluidInTank(tank).getAmount();
        return total;
    }
}
