package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;

import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneTankContent;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidAmountValueBox;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.port.FluidAmountSteps;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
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
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Scenario "fluidio" (issue #77, ADR-094): the <b>Fluid Intake</b> and the <b>Fluid Output</b> as a player builds and
 * uses them, with no bucket anywhere on the warehouse's side.
 * <p>
 * A Create Fluid Tank with 8000 mB of water, a Mechanical Pump and a pipe fill the intake through its back face; a crane
 * with a Crane Fluid Tank pumps the intake empty into a copper water bay, trip by trip, while the pump keeps filling
 * (act a). On the other side of the aisle a lever on the output orders the default 1000 mB, the crane pours them into the
 * output and a second pump on the output's north face draws them into an empty Create Fluid Tank; then the amount is set
 * to 750 on Create's value board and one more pulse brings exactly 750 (act b). A second Crane Fluid Tank fitted into
 * the output becomes its stock and is filled to 4000; a pulse is then served from the stock in the very tick of the
 * lever's edge (act c). A lava bucket clicked into the filter makes the crane take the water back into the bay before
 * lava fills the stock (act d), and a wrench takes the tank out with its lava (act e). Last, with the ledger stopped,
 * the output's faces must draw the filter fluid's name, Chocolate and Schokolade, and nothing without a filter (act f).
 * <p>
 * Every step a player takes is a real click: the tanks with {@link RealClicks} (the second one on the filter slot, which
 * the tank bypasses), the water and the lava bucket on the filter slot, the lever, the wrench, and the amount: use held on
 * the amount box until Create's {@link ValueSettingsScreen} opens, the cursor on row 1, column 30 through
 * {@link ScreenInput#valueBoardCell}, and the release through the screen's {@code mouseReleased}
 * ({@link ScreenInput#releaseUse}).
 * <p>
 * On <b>every server tick</b> ({@link ServerTickWatch}) the item census and {@link SceneFluidCensus} of the whole scene
 * match one ledger: the water and the lava totals never change (nothing leaves the box), the only item moves are the
 * tanks the player fits and takes out, each declared before its click; no crane job is ever a {@code FILL} and the
 * crane's head never holds an item. Frozen moments: the crane pumping at the intake, carrying, pouring into the bay,
 * pouring into the output, filling the stock and taking the water back; intake and output goggles in English and
 * German.
 * <p>
 * Grep {@code fluidio: ALL CHECKS PASSED in English and German}.
 */
public final class FluidIoVisualScenario implements VisualScenario {
    public static final String NAME = "fluidio";

    private static final String WORLD_FOLDER = "wareworks_visual_fluidio";
    private static final String TAG = NAME + ": ";

    private static final Direction AISLE = Direction.NORTH;
    private static final int RAILS = 6;
    private static final int CRANE_RPM = 128;
    private static final int PUMP_RPM = 128;

    private static final RackPosition WATER_BAY = RackPosition.of(1, 0, Side.RIGHT);
    private static final RackPosition LAVA_BAY = RackPosition.of(1, 0, Side.LEFT);
    private static final RackPosition INTAKE = RackPosition.of(4, 0, Side.RIGHT);
    private static final RackPosition OUTPUT = RackPosition.of(6, 1, Side.RIGHT);

    // Relative to the dock block: the right rack wall is x = 1, rack position n at z = -n, level l at y = l.
    private static final BlockPos INTAKE_REL = new BlockPos(1, 0, -4);
    /** On the intake's back face (east), pushing west into it. */
    private static final BlockPos INTAKE_PUMP = new BlockPos(2, 0, -4);
    private static final List<BlockPos> INTAKE_PIPES = List.of(new BlockPos(3, 0, -4));
    private static final BlockPos SOURCE_TANK = new BlockPos(4, 0, -4);
    private static final BlockPos INTAKE_PUMP_COG = new BlockPos(2, 0, -3);
    private static final BlockPos INTAKE_PUMP_MOTOR = new BlockPos(3, 0, -3);

    private static final BlockPos OUTPUT_REL = new BlockPos(1, 1, -6);
    /** On the output's north face, pushing north: it draws the released tank (its back face stays free for clicks). */
    private static final BlockPos OUTPUT_PUMP = new BlockPos(1, 1, -7);
    private static final List<BlockPos> OUTPUT_PIPES = List.of(new BlockPos(1, 1, -8));
    private static final BlockPos END_TANK = new BlockPos(1, 1, -9);
    private static final BlockPos OUTPUT_PUMP_COG = new BlockPos(2, 1, -7);
    private static final BlockPos OUTPUT_PUMP_MOTOR = new BlockPos(2, 1, -8);
    /** A floor lever on top of the output. */
    private static final BlockPos LEVER = new BlockPos(1, 2, -6);
    /** The face of the output the player clicks: its back, east, away from the aisle. */
    private static final Direction OUTPUT_FACE = Direction.EAST;

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final int SOURCE_MB = 8000;
    private static final int LAVA_MB = 4000;
    private static final int FIRST_PULSE_MB = FluidAmountSteps.DEFAULT_MB;
    /** The amount set on the board: row 1 (steps of 25), column 30. */
    private static final int BOARD_ROW = 1;
    private static final int BOARD_COLUMN = 30;
    private static final int SECOND_AMOUNT_MB = 750;
    private static final int STOCK_MB = FluidOutputBlockEntity.STOCK_CAPACITY;

    private static final int HOTBAR_DOCK_TANK = 0;
    private static final int HOTBAR_OUTPUT_TANK = 1;
    private static final int HOTBAR_WATER = 2;
    private static final int HOTBAR_LAVA = 3;
    private static final int HOTBAR_WRENCH = 4;
    private static final int HOTBAR_EMPTY = 8;

    private static final int CLEAR_MARGIN = 6;
    private static final int CLEAR_HEIGHT = 8;
    private static final int SCENE_READY_TIMEOUT_TICKS = 2400;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int BOARD_TIMEOUT_TICKS = 60;
    private static final int MOMENT_TIMEOUT_TICKS = 3000;
    private static final int TRIP_TIMEOUT_TICKS = 6000;
    private static final int SETTLE_TICKS = 6;
    private static final int HOVER_TICKS = 4;
    private static final long RUN_TIMEOUT_MILLIS = 12L * 60L * 1000L;

    private static final double DOCK_TOP = WarehouseRailBlock.HEIGHT_PIXELS / 16.0;
    private static final Vec3 DOCK_STRIP = new Vec3(0.88, DOCK_TOP, 0.5);
    private static final Vec3 DOCK_CLICK_EYE = new Vec3(2.6, 2.8, 0.0);
    /** Eye offset for a click on the output's back face: in front of it, a little above, clear of the ground. */
    private static final Vec3 OUTPUT_CLICK_EYE = new Vec3(1.6, 0.5, 0.0);
    private static final Vec3 LEVER_CLICK_EYE = new Vec3(0.8, 1.4, 0.6);

    private static final CameraView HALL = CameraView.of("hall", 6.5, 5.0, 1.5, 1.5, 0.8, -4.5);
    private static final CameraView MACHINES = CameraView.of("machines", 6.5, 3.2, -10.5, 1.8, 0.8, -5.5);
    private static final CameraView AISLE_VIEW = CameraView.of("aisle", 3.5, 4.5, 1.5, 0.5, 0.6, -3.0);
    private static final CameraView AT_INTAKE = CameraView.of("intake", -0.6, 2.2, -1.8, 0.9, 0.5, -3.5);
    private static final CameraView AT_BAY = CameraView.of("bay", 0.5, 2.1, -3.2, 0.7, 0.4, -0.5);
    private static final CameraView AT_OUTPUT = CameraView.of("output", -0.4, 2.4, -8.6, 0.8, 1.3, -5.5);
    /** At the intake's top face, which has no value box. */
    private static final CameraView INTAKE_GOGGLES = CameraView.of("goggles-intake", 2.6, 2.6, -2.6, 1.5, 1.0, -3.5);
    /** At a corner of the output's back face, away from both value boxes (an active box hides Create's overlay). */
    private static final CameraView OUTPUT_GOGGLES = CameraView.of("goggles-output", 3.6, 2.0, -5.0, 2.0, 1.15,
            -5.85);

    /**
     * Above the output's top face from the south, where the name reads upright: the crosshair rests on the face's
     * south edge, outside both value boxes' hit spheres, so Create shows the amount box with its number and highlights
     * neither box.
     */
    private static final CameraView OUTPUT_LABEL = CameraView.of("output-label", 1.5, 3.25, -4.45, 1.5, 2.0, -5.06);
    /** The client frames the label check waits for after its draw record was cleared. */
    private static final int LABEL_DRAW_TICKS = 5;
    private static final String CHOCOLATE_EN = "Chocolate";
    private static final String CHOCOLATE_DE = "Schokolade";

    /** A moment the per-tick watch freezes the ticks at. */
    private enum Moment {
        NONE, COLLECT_PUMPING, COLLECT_CARRYING, COLLECT_POURING, DELIVER_POURING, STOCK_FILLING, RECLAIM
    }

    /** A census the per-tick watch accepts once instead of the ledger, which it then becomes: a declared tank move. */
    private record Declared(String what, Map<ItemKey, Long> items, Map<FluidKey, Long> fluid) {
    }

    private final VisualLanguage language = new VisualLanguage(1200, SETTLE_TICKS);
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    @Nullable
    private volatile BlockPos origin;
    private volatile Map<ItemKey, Long> expectedItems = Map.of();
    private volatile Map<FluidKey, Long> expectedFluid = Map.of();
    @Nullable
    private volatile Declared declared;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile boolean ledgerOn;
    private volatile Moment armed = Moment.NONE;
    private volatile Moment reached = Moment.NONE;
    @Nullable
    private CranePhase trackedPhase;
    private long phaseSince;
    private boolean sourceFilled;
    private final Set<UUID> collectJobs = new HashSet<>();
    private final Set<UUID> deliverJobs = new HashSet<>();
    private final Set<UUID> reclaimJobs = new HashSet<>();
    private volatile int mostInIntake;
    // The stock act's watch: no pulse ever waits, and the pulse is served in the tick of the lever's edge.
    private volatile boolean stockWatch;
    private volatile boolean stockEdgeSeen;
    private boolean lastPowered;
    private int lastDelivered;
    private int lastStock;
    private volatile String englishIntakeHeader = "";
    private volatile String englishOutputHeader = "";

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
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "fluidio run"))
                .server(TAG + "clear the area and place the motors", this::placeMotors)
                .server(TAG + "build the aisle, the bays, the intake and the output with their pumps", this::buildScene)
                .serverUntil(TAG + "wait until the warehouse knows every member and the pump has filled the intake",
                        this::sceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "the player flies and wears goggles, with two tanks, the buckets and a wrench",
                        FluidIoVisualScenario::equipPlayer)
                .server(TAG + "take the baseline and start the per-tick ledger", this::startLedger);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(HALL, NAME);
        if (pass != VisualPass.FLYWHEEL)
            return;
        script.shotFrom(MACHINES, NAME);
        collectAct(script);
        deliverAct(script);
        amountAct(script);
        stockAct(script);
        reclaimAct(script);
        takeOutAct(script);
        script.server(TAG + "stop the per-tick ledger and check the run saw every trip", this::finishLedger);
        labelAct(script);
        script
                .client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in "
                        + "English and German (a pump filled the fluid intake, a crane with a Crane Fluid Tank "
                        + "emptied it into a water bay in {} trips, a lever pulse at the default brought {} mB to a "
                        + "pipe into a Create tank, the amount set to {} mB on Create's value board brought exactly "
                        + "that, a fitted stock tank filled to {} mB served a pulse in the tick of the edge, a lava "
                        + "filter made the crane take the water back ({} reclaim trips) before lava filled the stock, "
                        + "the wrench took the tank out with its lava; item and fluid ledger exact on every tick, no "
                        + "FILL job, nothing in the head; intake and output goggles in English and German; the "
                        + "filter fluid's name drawn under the amount on every player face, Chocolate and Schokolade)",
                        collectJobs.size(), FIRST_PULSE_MB, SECOND_AMOUNT_MB, STOCK_MB, reclaimJobs.size()));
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
            if (level.getBlockEntity(dock.offset(INTAKE_REL)) instanceof FluidIntakeBlockEntity intake)
                status.append(" intake=").append(intake.buffer().millibuckets());
            if (level.getBlockEntity(dock.offset(OUTPUT_REL)) instanceof FluidOutputBlockEntity output)
                status.append(" output: amount=").append(output.amountMb()).append(" released=")
                        .append(output.released().millibuckets()).append(" stock=")
                        .append(output.stockFitted() ? String.valueOf(output.stock().millibuckets()) : "none")
                        .append(" pending=").append(output.pendingMb());
        }
        status.append(GoggleShots.describeHover(context));
        return status.toString();
    }

    // --- act a: the pump fills the intake, the crane empties it into the bay ----------------------------------------

    private void collectAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_DOCK_TANK, "the first Crane Fluid Tank",
                stack -> stack.is(WareworksItems.CRANE_FLUID_TANK.get()));
        declareTankMove(script, "the dock's tank", 1, Optional.empty(), 0);
        arm(script, Moment.COLLECT_PUMPING);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, new ArmVisualScenario.Click("the dock with the Crane Fluid Tank",
                BlockPos.ZERO, Direction.UP, DOCK_STRIP, DOCK_CLICK_EYE));
        script.serverUntil(TAG + "wait until the dock has the tank and the ledger took it",
                        (server, context) -> {
                            check();
                            return dock(server.overworld(), context.origin()).hasTank() && declared == null;
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the click fitted an empty tank to the dock", (server, context) -> {
                    StackerCraneBlockEntity crane = dock(server.overworld(), context.origin());
                    if (!crane.tank().isEmpty() || crane.facing() != AISLE || !crane.isControllerLinked())
                        throw new VisualTestException("after the click the dock holds " + crane.tank().millibuckets()
                                + " mB, faces " + crane.facing() + ", linked " + crane.isControllerLinked());
                    clearHotbar(server, context, HOTBAR_DOCK_TANK);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click fitted the Crane Fluid Tank to the dock");
                });
        GoggleShots.reach(script, NAME, 0.0);
        waitFrozen(script, Moment.COLLECT_PUMPING, "the crane pumps the intake's water into its tank");
        script.camera(AT_INTAKE).shot("fluidio-collect-pumping");

        freezeAt(script, Moment.COLLECT_CARRYING, "the crane carries the intake's water to the bay");
        script.shotFrom(AISLE_VIEW, "fluidio-collect-carrying");

        freezeAt(script, Moment.COLLECT_POURING, "the crane pours the intake's water into the bay");
        script.camera(AT_BAY).shot("fluidio-collect-pouring");
        // Meanwhile the pump has filled the intake again.
        intakeGoggles(script, "fluidio-intake-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        intakeGoggles(script, "fluidio-intake-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");

        script.freeze(false)
                .serverUntil(TAG + "wait until all the water is in the bay and the crane rests", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    return bay(level, dock, WATER_BAY).millibuckets() == SOURCE_MB
                            && !intake(level, dock).hasFluid() && fluidAt(level, dock.offset(SOURCE_TANK),
                                    Fluids.WATER) == 0 && craneResting(level, dock);
                }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK the intake's water reached the bay trip by trip", (server, context) -> {
                    check();
                    if (collectJobs.size() < 2 || mostInIntake < 1)
                        throw new VisualTestException("the intake was emptied in " + collectJobs.size()
                                + " collect trips (the pump fills 8000 mB through a 4000 mB buffer)");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the pump filled the intake and the crane emptied it into the "
                            + "water bay in {} collect trips: the bay holds {} mB, the intake and the source tank are "
                            + "empty", collectJobs.size(), SOURCE_MB);
                });
    }

    private void intakeGoggles(VisualScript script, String label, String code) {
        // The buffer reaches the client with the goggle summary, synced under a game-time throttle the frozen ticks
        // hold back: observe it once and send it.
        script.server(TAG + "sync the intake's buffer the frozen ticks hold back", (server, context) -> {
            FluidIntakeBlockEntity intake = intake(server.overworld(), context.origin());
            intake.onGoggleObserved();
            intake.sendData();
        });
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, INTAKE_GOGGLES, label, pos -> pos.offset(INTAKE_REL),
                context -> clientIntake(context).buffer().millibuckets() > 0, context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(INTAKE_REL));
                    String header = WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_INTAKE).getString();
                    rememberOrRequireTranslated(code, header, true);
                    GoggleShots.requireLine(lines, header);
                    GoggleShots.requireLine(lines, WATER.hoverName().getString());
                    GoggleShots.requireLine(lines, WareworksLang.number(clientIntake(context).buffer().millibuckets())
                            .component().getString());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the intake's goggles in {} show its buffer: {}", code, lines);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- act b: the filter, a pulse at the default amount, the pump draws it off ------------------------------------

    private void deliverAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WATER, "the water bucket",
                stack -> stack.is(Items.WATER_BUCKET));
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, filterClick("the output's filter slot with a water bucket"));
        script.serverUntil(TAG + "wait until the output filters water", (server, context) -> {
                    check();
                    return output(server.overworld(), context.origin()).filterFluid().equals(Optional.of(WATER));
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the filter click set water and ordered nothing", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (output.amountMb() != FIRST_PULSE_MB || output.pendingMb() != 0 || output.stockFitted())
                        throw new VisualTestException("after the filter click the output has amount "
                                + output.amountMb() + ", pending " + output.pendingMb() + ", stock "
                                + output.stockFitted());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click with a water bucket set the output's filter; "
                            + "the amount is the default {} mB and nothing is ordered", FIRST_PULSE_MB);
                });
        arm(script, Moment.DELIVER_POURING);
        pulse(script, FIRST_PULSE_MB);
        waitFrozen(script, Moment.DELIVER_POURING, "the crane pours the pulse into the output");
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(AT_OUTPUT).shot("fluidio-deliver-pouring")
                // The goggle summary is synced under a game-time throttle the frozen ticks hold back.
                .server(TAG + "sync the output's goggle summary the frozen ticks hold back", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    output.onGoggleObserved();
                    output.sendData();
                });
        outputGoggles(script, "fluidio-output-goggles", "en_us");
        language.switchTo(script, TAG, "de_de");
        outputGoggles(script, "fluidio-output-goggles-de", "de_de");
        language.switchTo(script, TAG, "en_us");
        script.freeze(false);
        waitDrawnOff(script, FIRST_PULSE_MB, "the pulse at the default amount");
    }

    private void outputGoggles(VisualScript script, String label, String code) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.client(TAG + "clear the toasts", context -> context.minecraft().getToasts().clear());
        GoggleShots.shot(script, NAME, OUTPUT_GOGGLES, label, pos -> pos.offset(OUTPUT_REL),
                context -> clientOutput(context).filterFluid().isPresent(), context -> {
                    List<String> lines = GoggleShots.lines(context, context.origin().offset(OUTPUT_REL));
                    String header = WareworksLang.translateDirect(WareworksLang.GOGGLES_FLUID_OUTPUT).getString();
                    rememberOrRequireTranslated(code, header, false);
                    GoggleShots.requireLine(lines, header);
                    GoggleShots.requireLine(lines, WATER.hoverName().getString());
                    GoggleShots.requireLine(lines, WareworksLang.number(FIRST_PULSE_MB).component().getString());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the output's goggles in {} show amount, filter fluid and "
                            + "tanks: {}", code, lines);
                });
        GoggleShots.reach(script, NAME, 0.0);
    }

    private void rememberOrRequireTranslated(String code, String header, boolean intake) {
        String english = intake ? englishIntakeHeader : englishOutputHeader;
        if (code.equals("en_us")) {
            if (intake)
                englishIntakeHeader = header;
            else
                englishOutputHeader = header;
        } else if (header.isBlank() || header.equals(english)) {
            throw new VisualTestException("'" + header + "' is no translation of '" + english + "'");
        }
    }

    /**
     * Waits until the delivery the last pulse ordered has been drawn into the end tank: the crane rests, the output
     * holds nothing and waits for nothing, and the end tank holds exactly the pulses so far.
     */
    private void waitDrawnOff(VisualScript script, int pulseMb, String what) {
        int[] before = {-1};
        script.server(TAG + "note the end tank before " + what + " is drawn off",
                        (server, context) -> before[0] = endTankBefore)
                .serverUntil(TAG + "wait until " + what + " is in the end tank and the crane rests",
                        (server, context) -> {
                            check();
                            ServerLevel level = server.overworld();
                            BlockPos dock = context.origin();
                            FluidOutputBlockEntity output = output(level, dock);
                            return fluidAt(level, dock.offset(END_TANK), Fluids.WATER) == before[0] + pulseMb
                                    && output.released().isEmpty() && output.pendingMb() == 0
                                    && craneResting(level, dock);
                        }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK exactly " + what + " reached the end tank", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    int end = fluidAt(level, dock.offset(END_TANK), Fluids.WATER);
                    if (end != before[0] + pulseMb)
                        throw new VisualTestException("the end tank holds " + end + " mB, not " + (before[0] + pulseMb));
                    endTankBefore = end;
                    LOGGER.info(PREFIX + TAG + "CHECK PASS {} ({} mB) went from the bay through the crane's tank and "
                            + "the output into the end tank, which holds {} mB; the crane rests", what, pulseMb, end);
                });
    }

    /** What the end tank held after the last pulse was drawn off (server thread). */
    private int endTankBefore;

    /** A lever pulse with real clicks (on, then off); the server sees exactly {@code mb} more ordered or served. */
    private void pulse(VisualScript script, int mb) {
        RequesterVisualScenario.takeAnEmptyHand(script);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, RealClicks.click("the lever on the output (on)", LEVER, Direction.UP,
                LEVER_CLICK_EYE));
        script.serverUntil(TAG + "wait until the lever powers the output", (server, context) -> {
                    check();
                    return leverPowered(server.overworld(), context.origin());
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the rising edge ordered " + mb + " mB", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (!output.stockFitted() && output.pendingMb() != mb)
                        throw new VisualTestException("the pulse left " + output.pendingMb() + " mB pending, not " + mb);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real lever click ordered {} mB (pending {} mB, stock {})",
                            mb, output.pendingMb(), output.stockFitted() ? output.stock().millibuckets() : "none");
                });
        RealClicks.rightClick(script, NAME, RealClicks.click("the lever on the output (off)", LEVER, Direction.UP,
                LEVER_CLICK_EYE));
        script.serverUntil(TAG + "wait until the lever is off again", (server, context) -> {
            check();
            return !leverPowered(server.overworld(), context.origin());
        }, SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
    }

    // --- act b, second half: the amount on Create's value board -----------------------------------------------------

    private void amountAct(VisualScript script) {
        RequesterVisualScenario.takeAnEmptyHand(script);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        ArmVisualScenario.Click click = boxClick("the output's amount box", FluidAmountValueBox.amount());
        RealClicks.fly(script, NAME);
        script.camera(click.label(), context -> ArmVisualScenario.clickView(context, click));
        ArmVisualScenario.untilOrFail(script, TAG + "the crosshair is on the amount box",
                context -> ArmVisualScenario.aimedAt(context, click) && onBox(context, FluidAmountValueBox.amount()),
                RealClicks.AIM_TIMEOUT_TICKS, context -> "the crosshair hits " + ArmVisualScenario.describeHit(context));
        script.serverUntil(TAG + "the server has the player's answer to every teleport",
                        (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)),
                        SYNC_TIMEOUT_TICKS)
                .client(TAG + "press and hold the use button on the amount box", context -> {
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
                .client(TAG + "move the cursor to row " + BOARD_ROW + ", column " + BOARD_COLUMN, context -> {
                    ValueSettingsScreen board = board(context);
                    ScreenInput.hover(context.minecraft(), ScreenInput.valueBoardCell(board, BOARD_ROW, BOARD_COLUMN));
                    if (FluidAmountSteps.mbOf(BOARD_ROW, BOARD_COLUMN) != SECOND_AMOUNT_MB)
                        throw new VisualTestException("row " + BOARD_ROW + ", column " + BOARD_COLUMN + " is "
                                + FluidAmountSteps.mbOf(BOARD_ROW, BOARD_COLUMN) + " mB");
                })
                .waitTicks(HOVER_TICKS)
                .shotWithGui("fluidio-amount-board")
                .client(TAG + "release the use button on row " + BOARD_ROW + ", column " + BOARD_COLUMN,
                        context -> ScreenInput.releaseUse(context.minecraft(),
                                ScreenInput.valueBoardCell(board(context), BOARD_ROW, BOARD_COLUMN)))
                .until(TAG + "the board is closed", context -> context.minecraft().screen == null, SYNC_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until the server reads " + SECOND_AMOUNT_MB + " mB", (server, context) -> {
                    check();
                    return output(server.overworld(), context.origin()).amountMb() == SECOND_AMOUNT_MB;
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the board set the amount", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (output.pendingMb() != 0)
                        throw new VisualTestException("setting the amount ordered " + output.pendingMb() + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS use held on the amount box opened Create's value board; "
                            + "the release on row {}, column {} set {} mB on the server", BOARD_ROW, BOARD_COLUMN,
                            output.amountMb());
                });
        GoggleShots.reach(script, NAME, 0.0);
        pulse(script, SECOND_AMOUNT_MB);
        waitDrawnOff(script, SECOND_AMOUNT_MB, "the pulse at the board's amount");
    }

    private static ValueSettingsScreen board(VisualContext context) {
        if (context.minecraft().screen instanceof ValueSettingsScreen board)
            return board;
        throw new VisualTestException("the value board is not open (screen: " + context.minecraft().screen + ")");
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

    // --- act c: the stock tank ----------------------------------------------------------------------------------------

    private void stockAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_OUTPUT_TANK, "the second Crane Fluid Tank",
                stack -> stack.is(WareworksItems.CRANE_FLUID_TANK.get()));
        declareTankMove(script, "the output's stock tank", 1, Optional.empty(), 0);
        script.server(TAG + "watch every tick of the stock act: no pulse may wait", (server, context) -> {
            FluidOutputBlockEntity output = output(server.overworld(), context.origin());
            lastPowered = leverPowered(server.overworld(), context.origin());
            lastDelivered = delivered(server.overworld(), context.origin());
            lastStock = output.stock().millibuckets();
            stockEdgeSeen = false;
            stockWatch = true;
        });
        arm(script, Moment.STOCK_FILLING);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        // On the filter slot: the tank bypasses Create's box and is fitted, it never becomes the filter.
        RealClicks.rightClick(script, NAME, filterClick("the output's filter slot with the second tank"));
        script.serverUntil(TAG + "wait until the output has its stock tank and the ledger took it",
                        (server, context) -> {
                            check();
                            return output(server.overworld(), context.origin()).stockFitted() && declared == null;
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the tank was fitted, not made the filter", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (!output.filterFluid().equals(Optional.of(WATER)) || output.pendingMb() != 0)
                        throw new VisualTestException("after the tank click the output filters "
                                + output.filterFluid() + " with " + output.pendingMb() + " mB pending");
                    clearHotbar(server, context, HOTBAR_OUTPUT_TANK);
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click with a Crane Fluid Tank on the filter slot "
                            + "fitted it as the stock tank; the filter is still water");
                });
        GoggleShots.reach(script, NAME, 0.0);
        waitFrozen(script, Moment.STOCK_FILLING, "the crane pours water into the stock tank");
        script.camera(AT_OUTPUT).shot("fluidio-stock-filling")
                .freeze(false)
                .serverUntil(TAG + "wait until the stock tank is full and the crane rests", (server, context) -> {
                    check();
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    return output.stock().millibuckets() == STOCK_MB && output.stock().fluid()
                            .equals(Optional.of(WATER)) && craneResting(server.overworld(), context.origin());
                }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "note the end tank and the stock before the pulse", (server, context) -> {
                    lastPowered = leverPowered(server.overworld(), context.origin());
                    lastDelivered = delivered(server.overworld(), context.origin());
                    lastStock = output(server.overworld(), context.origin()).stock().millibuckets();
                });
        pulse(script, SECOND_AMOUNT_MB);
        waitDrawnOff(script, SECOND_AMOUNT_MB, "the pulse served from the stock");
        script.serverUntil(TAG + "wait until the stock is refilled and the crane rests", (server, context) -> {
                    check();
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    return output.stock().millibuckets() == STOCK_MB && craneResting(server.overworld(),
                            context.origin());
                }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK the pulse was served in the tick of the edge", (server, context) -> {
                    check();
                    stockWatch = false;
                    if (!stockEdgeSeen)
                        throw new VisualTestException("the per-tick watch never saw the lever's rising edge");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS with the stock tank fitted the pulse was served in the tick "
                            + "of the lever's edge: {} mB from the stock into the released tank, no pulse ever waited "
                            + "for a crane, and the crane refilled the stock afterwards", SECOND_AMOUNT_MB);
                });
    }

    // --- act d: a lava filter, the water comes back ------------------------------------------------------------------

    private void reclaimAct(VisualScript script) {
        UUID[] demand = {null};
        script.server(TAG + "note the output's demand before the filter change",
                (server, context) -> demand[0] = output(server.overworld(), context.origin()).demandId());
        RequesterVisualScenario.selectHotbar(script, HOTBAR_LAVA, "the lava bucket",
                stack -> stack.is(Items.LAVA_BUCKET));
        arm(script, Moment.RECLAIM);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, filterClick("the output's filter slot with a lava bucket"));
        script.serverUntil(TAG + "wait until the output filters lava", (server, context) -> {
                    check();
                    return output(server.overworld(), context.origin()).filterFluid().equals(Optional.of(LAVA));
                }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the filter change renewed the demand and asks for a reclaim", (server, context) -> {
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (output.demandId().equals(demand[0]) || output.pendingMb() != 0
                            || !output.reclaimFluid().equals(Optional.of(WATER)))
                        throw new VisualTestException("after the lava click the output has demand "
                                + output.demandId() + " (was " + demand[0] + "), pending " + output.pendingMb()
                                + ", reclaims " + output.reclaimFluid());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real click with a lava bucket changed the filter: a new "
                            + "demand, no pulse waiting, the stock's water must go back first");
                });
        GoggleShots.reach(script, NAME, 0.0);
        waitFrozen(script, Moment.RECLAIM, "the crane pumps the stock's water back into its tank");
        script.camera(AT_OUTPUT).shot("fluidio-reclaim")
                .freeze(false)
                .serverUntil(TAG + "wait until the water is back and lava fills the stock", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    FluidOutputBlockEntity output = output(level, dock);
                    return output.stock().millibuckets() == LAVA_MB && output.stock().fluid().equals(Optional.of(LAVA))
                            && output.released().isEmpty() && craneResting(level, dock);
                }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK the water went back before the lava came", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    BlockPos dock = context.origin();
                    int inBay = bay(level, dock, WATER_BAY).millibuckets();
                    int end = fluidAt(level, dock.offset(END_TANK), Fluids.WATER);
                    if (reclaimJobs.isEmpty() || inBay + end != SOURCE_MB || bay(level, dock, LAVA_BAY)
                            .millibuckets() != 0)
                        throw new VisualTestException("after the lava filled the stock: " + reclaimJobs.size()
                                + " reclaim trips, water bay " + inBay + " mB, end tank " + end + " mB, lava bay "
                                + bay(level, dock, LAVA_BAY).millibuckets() + " mB");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS the water came back in {} reclaim trip(s) (bay {} mB, end "
                            + "tank {} mB), then {} mB of lava filled the stock", reclaimJobs.size(), inBay, end,
                            LAVA_MB);
                })
                .shotFrom(AT_OUTPUT, "fluidio-lava-stock");
    }

    // --- act e: the wrench takes the tank out with its lava ----------------------------------------------------------

    private void takeOutAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_WRENCH, "the wrench",
                stack -> stack.is(AllItems.WRENCH.get()));
        declareTankMove(script, "the stock tank taken out with its lava", -1, Optional.of(LAVA), -LAVA_MB);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, filterClick("the output with the wrench"));
        script.serverUntil(TAG + "wait until the output has no stock tank and the ledger took it",
                        (server, context) -> {
                            check();
                            return !output(server.overworld(), context.origin()).stockFitted() && declared == null;
                        }, SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the tank came out into the inventory with its lava", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    int tanks = 0;
                    Optional<CraneTankContent> content = Optional.empty();
                    for (ItemStack stack : player.getInventory().items)
                        if (stack.is(WareworksItems.CRANE_FLUID_TANK.get())) {
                            tanks += stack.getCount();
                            content = CraneFluidTankItem.content(stack);
                        }
                    FluidOutputBlockEntity output = output(server.overworld(), context.origin());
                    if (tanks != 1 || content.flatMap(CraneTankContent::fluidKey).filter(LAVA::equals).isEmpty()
                            || content.get().millibuckets() != LAVA_MB
                            || output.facing() != inward(layout(context.origin()), OUTPUT))
                        throw new VisualTestException("the take-out gave " + tanks + " tank(s) holding " + content
                                + "; the output faces " + output.facing());
                    LOGGER.info(PREFIX + TAG + "CHECK PASS a real wrench click took the stock tank out into the "
                            + "inventory holding {} mB of lava; the output did not turn", LAVA_MB);
                });
        GoggleShots.reach(script, NAME, 0.0);
        script.shotFrom(AT_OUTPUT, "fluidio-takeout");
    }

    // --- act f: the filter fluid's name on the faces ----------------------------------------------------------------

    /**
     * The follow-up to issue #77 (ADR-094 amendment): the owner could not tell a chocolate bucket from the dark top
     * panel, so every player face draws the filter fluid's name under the amount. Runs after the ledger stopped: the
     * lever on the top face is taken away so the face is seen whole, the filter is cleared (no label may be drawn) and
     * set to chocolate on the server; then the renderer's own draw record must hold the game's name on exactly the
     * faces with the boxes, in English and in German.
     */
    private void labelAct(VisualScript script) {
        RequesterVisualScenario.selectHotbar(script, HOTBAR_EMPTY, "an empty hand", ItemStack::isEmpty);
        script.server(TAG + "take the lever off the top face and clear the output's filter", (server, context) -> {
                    ServerLevel level = server.overworld();
                    level.setBlock(context.origin().offset(LEVER), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    output(level, context.origin()).filterBehaviour().setFilter(ItemStack.EMPTY);
                })
                .until(TAG + "the client sees the output without a filter",
                        context -> clientOutput(context).filterFluid().isEmpty(), SYNC_TIMEOUT_TICKS)
                .camera(OUTPUT_LABEL)
                .client(TAG + "clear what the output's label drew", context -> clientOutput(context).forgetDrawnLabels())
                .waitTicks(LABEL_DRAW_TICKS)
                .client(TAG + "CHECK no label without a filter", context -> {
                    FluidOutputBlockEntity output = clientOutput(context);
                    for (Direction face : Direction.values())
                        if (output.drawnLabel(face) != null)
                            throw new VisualTestException("without a filter the output drew '"
                                    + output.drawnLabel(face) + "' on its " + face + " face");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS without a filter the output draws no fluid name");
                })
                .server(TAG + "set the output's filter to a chocolate bucket", (server, context) -> {
                    ItemStack bucket = new ItemStack(AllFluids.CHOCOLATE.get().getBucket());
                    if (!output(server.overworld(), context.origin()).filterBehaviour().setFilter(bucket))
                        throw new VisualTestException("the output refused a chocolate bucket as its filter");
                })
                .until(TAG + "the client sees the chocolate filter",
                        context -> clientOutput(context).filterFluid().isPresent(), SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        labelShot(script, "fluidio-output-label", "en_us", CHOCOLATE_EN);
        language.switchTo(script, TAG, "de_de");
        labelShot(script, "fluidio-output-label-de", "de_de", CHOCOLATE_DE);
        language.switchTo(script, TAG, "en_us");
        GoggleShots.reach(script, NAME, 0.0);
        script.client(TAG + "stop recording the output's labels", context -> clientOutput(context).stopDrawnLabels());
    }

    /** Checks that the renderer drew {@code expected} on every player face and nowhere else, then shoots the top face. */
    private static void labelShot(VisualScript script, String label, String code, String expected) {
        script.camera(OUTPUT_LABEL)
                .client(TAG + "clear what the output's label drew", context -> clientOutput(context).forgetDrawnLabels())
                .waitTicks(LABEL_DRAW_TICKS)
                .client(TAG + "CHECK the output drew '" + expected + "' on its player faces", context -> {
                    FluidOutputBlockEntity output = clientOutput(context);
                    String name = output.filterFluid().map(fluid -> fluid.hoverName().getString()).orElse("");
                    if (!name.equals(expected))
                        throw new VisualTestException("in " + code + " the filter fluid is called '" + name
                                + "', expected '" + expected + "'");
                    BlockState state = output.getBlockState();
                    List<Direction> drawn = new ArrayList<>();
                    for (Direction face : Direction.values()) {
                        String text = output.drawnLabel(face);
                        boolean player = FluidAmountValueBox.isPlayerFace(state, face);
                        if (player != expected.equals(text) || (!player && text != null))
                            throw new VisualTestException("in " + code + " the output drew '" + text + "' on its "
                                    + face + " face (a player face: " + player + ")");
                        if (player)
                            drawn.add(face);
                    }
                    if (!drawn.contains(Direction.UP))
                        throw new VisualTestException("the top face drew no label");
                    LOGGER.info(PREFIX + TAG + "CHECK PASS in {} the output drew '{}' on its faces {} and none on {} "
                            + "or the bottom", code, expected, drawn, output.facing());
                })
                .shot(label);
    }

    // --- clicks --------------------------------------------------------------------------------------------------------

    /** A click on the filter slot of the output's back face (also where the tank and the wrench are clicked). */
    private static ArmVisualScenario.Click filterClick(String label) {
        return boxClick(label, FluidAmountValueBox.filter());
    }

    /** A click on {@code box} of the output's back face: the point Create's own transform puts the box at. */
    private static ArmVisualScenario.Click boxClick(String label, FluidAmountValueBox box) {
        Vec3 local = box.fromSide(OUTPUT_FACE).getLocalOffset(null, null, null);
        return new ArmVisualScenario.Click(label, OUTPUT_REL, OUTPUT_FACE, local, OUTPUT_CLICK_EYE);
    }

    // --- the ledger ----------------------------------------------------------------------------------------------------

    private void startLedger(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box is not fully loaded");
        expectedItems = SceneItemCensus.take(level, censusBox);
        expectedFluid = SceneFluidCensus.take(level, censusBox, expectedItems);
        if (expectedFluid.getOrDefault(WATER, 0L) != SOURCE_MB || expectedFluid.getOrDefault(LAVA, 0L) != LAVA_MB)
            throw new VisualTestException("the baseline lacks the source water or the bay's lava: "
                    + SceneFluidCensus.describe(expectedFluid));
        LOGGER.info(PREFIX + TAG + "baseline census {} and {}", SceneItemCensus.describe(expectedItems),
                SceneFluidCensus.describe(expectedFluid));
        watch = ServerTickWatch.start(NAME, this::tick);
        ledgerOn = true;
    }

    /**
     * Declares the census the next tank click leaves: {@code tanks} more plain tank items in the scene and
     * {@code mb} more of {@code fluid}. The watch accepts it once, from the tick the click lands, as the new ledger.
     */
    private void declareTankMove(VisualScript script, String what, int tanks, Optional<FluidKey> fluid, int mb) {
        script.server(TAG + "declare the census after " + what, (server, context) -> {
            check();
            Map<ItemKey, Long> items = SceneItemCensus.plus(expectedItems, tankItem(), tanks);
            Map<FluidKey, Long> fluids = fluid.map(key -> SceneFluidCensus.plus(expectedFluid, key, mb))
                    .orElse(expectedFluid);
            declared = new Declared(what, items, fluids);
        });
    }

    /**
     * Every server tick: no {@code FILL} job and nothing in the crane's head; the item and the fluid census of the
     * scene equal the ledger (or, once, a declared tank move, which then becomes the ledger); the stock act's rules;
     * then the armed moment, if reached, freezes the ticks.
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
        crane.currentJob().ifPresent(job -> {
            switch (job.type()) {
                case FILL -> throw new VisualTestException("the crane has a FILL job: " + job);
                case TANK_COLLECT -> collectJobs.add(job.id());
                case TANK_DELIVER -> deliverJobs.add(job.id());
                case TANK_RECLAIM -> reclaimJobs.add(job.id());
                default -> {
                }
            }
        });
        if (!crane.heldItems().isEmpty())
            throw new VisualTestException("the crane's head holds " + crane.heldItems().entries());
        FluidIntakeBlockEntity intake = intake(level, dock);
        mostInIntake = Math.max(mostInIntake, intake.buffer().millibuckets());

        Map<ItemKey, Long> items = SceneItemCensus.take(level, censusBox);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        if (!items.equals(expectedItems) || !fluid.equals(expectedFluid)) {
            Declared move = declared;
            if (move == null || !items.equals(move.items()) || !fluid.equals(move.fluid()))
                throw new VisualTestException("conservation violated: items " + SceneItemCensus.describe(items)
                        + " and fluid " + SceneFluidCensus.describe(fluid) + ", the ledger says "
                        + SceneItemCensus.describe(expectedItems) + " and " + SceneFluidCensus.describe(expectedFluid)
                        + (move == null ? "" : " (or after " + move.what() + " " + SceneItemCensus.describe(
                                move.items()) + " and " + SceneFluidCensus.describe(move.fluid()) + ")"));
            expectedItems = move.items();
            expectedFluid = move.fluid();
            declared = null;
            LOGGER.info(PREFIX + TAG + "ledger: {} landed (game time {}): {} and {}", move.what(),
                    level.getGameTime(), SceneItemCensus.describe(items), SceneFluidCensus.describe(fluid));
        }

        FluidOutputBlockEntity output = output(level, dock);
        if (stockWatch)
            stockTick(level, dock, output);

        CranePhase phase = crane.craneState().phase();
        long now = level.getGameTime();
        if (phase != trackedPhase) {
            trackedPhase = phase;
            phaseSince = now;
        }
        Moment moment = armed;
        if (moment != Moment.NONE && reachedMoment(moment, crane, phase, now - phaseSince, output)) {
            server.tickRateManager().setFrozen(true);
            armed = Moment.NONE;
            reached = moment;
            LOGGER.info(PREFIX + TAG + "frozen at {} (game time {}): phase {} for {} ticks, crane tank {} mB of {}, "
                    + "intake {} mB, output released {} mB, stock {} mB", moment, now, phase, now - phaseSince,
                    crane.tank().millibuckets(), crane.tank().fluid(), intake.buffer().millibuckets(),
                    output.released().millibuckets(), output.stock().millibuckets());
        }
    }

    /**
     * The stock act on every tick: a pulse never waits for a crane, and in the tick of the lever's rising edge exactly
     * the amount moved from the stock into the released tank (the released tank plus the end tank rose by it; the
     * player's pump may have moved part of it on already).
     */
    private void stockTick(ServerLevel level, BlockPos dock, FluidOutputBlockEntity output) {
        if (output.pendingMb() > 0)
            throw new VisualTestException("with the stock tank fitted a pulse waits: " + output.pendingMb() + " mB");
        boolean powered = leverPowered(level, dock);
        int deliveredNow = delivered(level, dock);
        int stockNow = output.stock().millibuckets();
        if (powered && !lastPowered) {
            int rose = deliveredNow - lastDelivered;
            int fell = lastStock - stockNow;
            if (rose != output.amountMb() || fell != output.amountMb())
                throw new VisualTestException("in the tick of the lever's edge the released and end tanks rose by "
                        + rose + " mB and the stock fell by " + fell + " mB, not " + output.amountMb());
            stockEdgeSeen = true;
            LOGGER.info(PREFIX + TAG + "CHECK PASS in the tick of the lever's edge (game time {}) {} mB moved from the "
                    + "stock into the released tank, with nothing pending", level.getGameTime(), rose);
        }
        lastPowered = powered;
        lastDelivered = deliveredNow;
        lastStock = stockNow;
    }

    private static boolean reachedMoment(Moment moment, StackerCraneBlockEntity crane, CranePhase phase, long inPhase,
            FluidOutputBlockEntity output) {
        Optional<JobType> type = crane.currentJob().map(TransportJob::type);
        int half = Math.max(1, WareworksConfig.transferTicks() / 2);
        return switch (moment) {
            case COLLECT_PUMPING -> is(type, JobType.TANK_COLLECT) && phase == CranePhase.PICK && inPhase >= half;
            case COLLECT_CARRYING -> is(type, JobType.TANK_COLLECT) && phase == CranePhase.TRAVEL_TO_TARGET
                    && inPhase >= 1 && crane.tank().millibuckets() > 0;
            case COLLECT_POURING -> is(type, JobType.TANK_COLLECT) && phase == CranePhase.DROP && inPhase >= half;
            case DELIVER_POURING -> is(type, JobType.TANK_DELIVER) && phase == CranePhase.DROP && inPhase >= half
                    && !output.stockFitted();
            case STOCK_FILLING -> is(type, JobType.TANK_DELIVER) && phase == CranePhase.DROP && inPhase >= half
                    && output.stockFitted();
            case RECLAIM -> is(type, JobType.TANK_RECLAIM) && phase == CranePhase.PICK && inPhase >= half;
            case NONE -> false;
        };
    }

    private static boolean is(Optional<JobType> type, JobType expected) {
        return type.filter(expected::equals).isPresent();
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
    }

    private void arm(VisualScript script, Moment moment) {
        script.server(TAG + "arm the moment " + moment, (server, context) -> {
            reached = Moment.NONE;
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

    /** Arms {@code moment}, unfreezes, and waits until the per-tick watch has frozen the ticks there. */
    private void freezeAt(VisualScript script, Moment moment, String what) {
        arm(script, moment);
        script.freeze(false);
        waitFrozen(script, moment, what);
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
        Map<ItemKey, Long> items = SceneItemCensus.take(level, censusBox);
        Map<FluidKey, Long> fluid = SceneFluidCensus.take(level, censusBox, items);
        if (!items.equals(expectedItems) || !fluid.equals(expectedFluid) || fluid.getOrDefault(WATER, 0L) != SOURCE_MB
                || fluid.containsKey(LAVA))
            throw new VisualTestException("the final census is " + SceneItemCensus.describe(items) + " / "
                    + SceneFluidCensus.describe(fluid));
        if (collectJobs.isEmpty() || deliverJobs.size() < 4 || reclaimJobs.isEmpty())
            throw new VisualTestException("the run saw " + collectJobs.size() + " collect, " + deliverJobs.size()
                    + " delivery and " + reclaimJobs.size() + " reclaim trips");
        LOGGER.info(PREFIX + TAG + "CHECK PASS {} server ticks watched: {} collect, {} delivery and {} reclaim trips, "
                + "the final census {} / {} (all {} mB of water still in the scene: bay {} mB, end tank {} mB)",
                running.ticks(), collectJobs.size(), deliverJobs.size(), reclaimJobs.size(),
                SceneItemCensus.describe(items), SceneFluidCensus.describe(fluid), SOURCE_MB,
                bay(level, dock, WATER_BAY).millibuckets(), fluidAt(level, dock.offset(END_TANK), Fluids.WATER));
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
        motorAt(level, dock.offset(INTAKE_PUMP_MOTOR), Direction.WEST);
        motorAt(level, dock.offset(OUTPUT_PUMP_MOTOR), Direction.SOUTH);
    }

    private static void motorAt(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING,
                facing));
    }

    private void buildScene(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        motor(level, dock.below()).generatedSpeed.setValue(CRANE_RPM);
        motor(level, dock.offset(INTAKE_PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);
        motor(level, dock.offset(OUTPUT_PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);
        level.setBlockAndUpdate(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int n = 1; n <= RAILS; n++)
            level.setBlockAndUpdate(dock.relative(AISLE, n),
                    WareworksBlocks.WAREHOUSE_RAIL.getDefaultState().setValue(WarehouseRailBlock.AXIS, AISLE.getAxis()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));

        BranchLayout layout = layout(dock);
        requireAt(layout.rackPos(INTAKE), dock.offset(INTAKE_REL), "the intake");
        requireAt(layout.rackPos(OUTPUT), dock.offset(OUTPUT_REL), "the output");
        for (RackPosition rack : List.of(WATER_BAY, LAVA_BAY))
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, layout.sideDirection(rack.side())));
        if (!bay(level, dock, WATER_BAY).setStoreFilter(new ItemStack(Items.WATER_BUCKET))
                || !bay(level, dock, LAVA_BAY).setStoreFilter(new ItemStack(Items.LAVA_BUCKET)))
            throw new VisualTestException("a bay refused its store filter");
        if (bay(level, dock, LAVA_BAY).fill(new FluidStack(Fluids.LAVA, LAVA_MB), false) != LAVA_MB)
            throw new VisualTestException("the lava bay refused the lava");
        level.setBlockAndUpdate(layout.rackPos(INTAKE), WareworksBlocks.FLUID_INTAKE.getDefaultState()
                .setValue(FluidIntakeBlock.FACING, inward(layout, INTAKE)));
        level.setBlockAndUpdate(layout.rackPos(OUTPUT), WareworksBlocks.FLUID_OUTPUT.getDefaultState()
                .setValue(FluidOutputBlock.FACING, inward(layout, OUTPUT)));
        level.setBlockAndUpdate(dock.offset(LEVER), Blocks.LEVER.defaultBlockState()
                .setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.FACING, Direction.EAST)
                .setValue(LeverBlock.POWERED, false));

        // The player's machines: a Create Fluid Tank pumped into the intake's back, the output's north face pumped
        // into an empty Create Fluid Tank. Tanks and pumps first, then the pipes, the cogs last.
        level.setBlockAndUpdate(dock.offset(SOURCE_TANK), AllBlocks.FLUID_TANK.getDefaultState());
        level.setBlockAndUpdate(dock.offset(END_TANK), AllBlocks.FLUID_TANK.getDefaultState());
        level.setBlockAndUpdate(dock.offset(INTAKE_PUMP), AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.WEST));
        level.setBlockAndUpdate(dock.offset(OUTPUT_PUMP), AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH));
        placePipes(level, dock, INTAKE_PUMP, INTAKE_PIPES, SOURCE_TANK);
        placePipes(level, dock, OUTPUT_PUMP, OUTPUT_PIPES, END_TANK);
        level.setBlockAndUpdate(dock.offset(INTAKE_PUMP_COG), AllBlocks.COGWHEEL.getDefaultState()
                .setValue(CogWheelBlock.AXIS, Direction.Axis.X));
        level.setBlockAndUpdate(dock.offset(OUTPUT_PUMP_COG), AllBlocks.COGWHEEL.getDefaultState()
                .setValue(CogWheelBlock.AXIS, Direction.Axis.Z));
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

    /**
     * The warehouse knows every member and the lava, and the source tank was filled (once its block entity can take
     * it) and the pump has filled the intake's buffer: the pump then stalls, since no crane has a tank yet.
     */
    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        if (!sourceFilled) {
            IFluidHandler source = level.getCapability(Capabilities.FluidHandler.BLOCK, dock.offset(SOURCE_TANK), null);
            if (source == null)
                return false;
            int filled = source.fill(new FluidStack(Fluids.WATER, SOURCE_MB), IFluidHandler.FluidAction.EXECUTE);
            if (filled != SOURCE_MB)
                throw new VisualTestException("the source tank took " + filled + " of " + SOURCE_MB + " mB");
            sourceFilled = true;
        }
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(level,
                dock.offset(INTAKE_REL));
        if (controller == null || crane == null || intake == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked() && !crane.hasTank()
                && controller.fluidInputStations().size() == 1 && controller.fluidOutputStations().size() == 1
                && controller.fluidStockIndex().count(LAVA) == LAVA_MB && controller.fluidStockIndex().count(WATER) == 0
                && intake.buffer().millibuckets() == FluidIntakeBlockEntity.CAPACITY;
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
        player.getInventory().setItem(HOTBAR_DOCK_TANK, WareworksItems.CRANE_FLUID_TANK.asStack());
        player.getInventory().setItem(HOTBAR_OUTPUT_TANK, WareworksItems.CRANE_FLUID_TANK.asStack());
        player.getInventory().setItem(HOTBAR_WATER, new ItemStack(Items.WATER_BUCKET));
        player.getInventory().setItem(HOTBAR_LAVA, new ItemStack(Items.LAVA_BUCKET));
        player.getInventory().setItem(HOTBAR_WRENCH, AllItems.WRENCH.asStack());
        player.getInventory().selected = HOTBAR_EMPTY;
        player.inventoryMenu.broadcastChanges();
    }

    /** A creative player keeps a fitted item: it leaves the hotbar, so the inventory ends with exactly one tank. */
    private static void clearHotbar(MinecraftServer server, VisualContext context, int slot) {
        ServerPlayer player = context.serverPlayer(server);
        player.getInventory().setItem(slot, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
    }

    // --- positions, block entities and amounts -----------------------------------------------------------------------

    /** The Crane Fluid Tank's key, looked up late: the scenario class loads before the item registry is bound. */
    private static ItemKey tankItem() {
        return ItemKey.of(WareworksItems.CRANE_FLUID_TANK.get());
    }

    private static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    private static Direction inward(BranchLayout layout, RackPosition rack) {
        return layout.sideDirection(rack.side()).getOpposite();
    }

    private static boolean craneResting(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = dock(level, dock);
        return crane.currentJob().isEmpty() && crane.craneState().phase() == CranePhase.IDLE && crane.tank().isEmpty();
    }

    private static boolean leverPowered(ServerLevel level, BlockPos dock) {
        BlockState state = level.getBlockState(dock.offset(LEVER));
        if (!(state.getBlock() instanceof LeverBlock))
            throw new VisualTestException("the lever on the output is gone: " + state);
        return state.getValue(LeverBlock.POWERED);
    }

    /** What the output has handed out so far: its released tank plus the end tank the player's pump fills. */
    private static int delivered(ServerLevel level, BlockPos dock) {
        FluidOutputBlockEntity output = output(level, dock);
        int released = output.released().fluid().filter(WATER::equals).isPresent() ? output.released().millibuckets()
                : 0;
        return released + fluidAt(level, dock.offset(END_TANK), Fluids.WATER);
    }

    private static StackerCraneBlockEntity dock(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is missing");
        return crane;
    }

    private static FluidIntakeBlockEntity intake(ServerLevel level, BlockPos dock) {
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(level,
                dock.offset(INTAKE_REL));
        if (intake == null)
            throw new VisualTestException("the fluid intake is missing");
        return intake;
    }

    private static FluidOutputBlockEntity output(ServerLevel level, BlockPos dock) {
        FluidOutputBlockEntity output = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(level,
                dock.offset(OUTPUT_REL));
        if (output == null)
            throw new VisualTestException("the fluid output is missing");
        return output;
    }

    private static FluidBayBlockEntity bay(ServerLevel level, BlockPos dock, RackPosition rack) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(rack));
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + rack + " is missing");
        return bay;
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

    private static FluidIntakeBlockEntity clientIntake(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(INTAKE_REL))
                instanceof FluidIntakeBlockEntity intake))
            throw new VisualTestException("the client has no fluid intake");
        return intake;
    }

    private static FluidOutputBlockEntity clientOutput(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(OUTPUT_REL))
                instanceof FluidOutputBlockEntity output))
            throw new VisualTestException("the client has no fluid output");
        return output;
    }
}
