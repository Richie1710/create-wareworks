package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.tterrag.registrate.util.entry.ItemProviderEntry;

import dev.wareworks.content.crane.CraneBeaconItem;
import dev.wareworks.content.crane.CraneDoorBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.core.crane.CraneLampState;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.api.registration.SceneRegistryAccess;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Scenario "ponder": opens the real Ponder UI for every Wareworks item and screenshots each scene at three moments
 * (M5, ADR-016).
 * <p>
 * This is the only automated way to see that the scenes actually work. Compiling a scene runs its storyboard against a
 * real {@code PonderLevel}, places the schematic, runs every instruction and renders the blocks and block entities with
 * their block entity renderers, so this run catches a missing schematic, an out-of-bounds {@code setBlock}, a crashing
 * instruction, a raw lang key and a crane that does not move. A storyboard that throws propagates out of
 * {@code PonderUI.of}, which fails the harness with a crash report and a non-zero Gradle exit code.
 * <p>
 * Per subject the scenario asserts the <b>number of registered scenes</b> before opening the UI, so a lost or duplicated
 * {@code addStoryBoard} fails the run rather than silently changing the screenshots.
 * <p>
 * Scenes are advanced with {@code PonderUI#mouseScrolled} (the public route to its protected {@code scroll}), which
 * returns false at the last scene, and moments are reached with {@code PonderUI#seekToTime}, which fast-forwards the
 * scene deterministically (the crane's block entity ticks along with it, so its pose at a moment is reproducible).
 * <p>
 * Ponder never uses Flywheel ({@code VisualizationManager.supportsVisualization} is false for a {@code PonderLevel}),
 * so the second pass only re-shoots one scene as a regression check instead of the whole tour.
 */
public final class PonderVisualScenario implements VisualScenario {
    public static final String NAME = "ponder";

    private static final int OPEN_TIMEOUT_TICKS = 200;
    /** Ticks after opening or switching a scene before the first shot (widget fade-in). */
    private static final int SETTLE_TICKS = 10;
    /** Ticks after a seek, so the frame after the fast-forward has been rendered. */
    private static final int SEEK_SETTLE_TICKS = 3;

    /**
     * Fractions of a scene's total time that get a screenshot, and their shot labels. Every scene spends its first
     * third introducing blocks and its last two thirds running the crane, so these land on the reveal, on a transfer
     * and on the closing beat rather than all three in the introduction.
     */
    private static final int[] MOMENT_PERCENT = {20, 60, 90};
    private static final String[] MOMENT_LABEL = {"start", "middle", "end"};
    private static final String DOOR_SILL_LABEL = "door-sill";
    /** The subject after whose middle shot the door's drawn frames are checked (Review Focus 4 of the door plan). */
    private static final String CRANE_DOOR_LABEL = "crane-door";
    private static final double FULLY_OPEN = 1.0 - 1e-9;
    /** The subject whose scene is swept for every lamp state after its last shot (crane lights, issue #65). */
    private static final String CRANE_BEACON_LABEL = "crane-beacon";
    /** Scene ticks between two samples of the lamp sweep. */
    private static final int LAMP_SWEEP_STEP = 2;

    /**
     * One pondered item.
     *
     * @param label          short name used in shot labels
     * @param block          the block (or item) whose item opens the scenes
     * @param expectedScenes how many storyboards {@code WareworksPonderScenes} registers for it
     */
    private record Subject(String label, ItemProviderEntry<?, ?> block, int expectedScenes) {
        ResourceLocation id() {
            return BuiltInRegistries.ITEM.getKey(block.asItem());
        }
    }

    private static final List<Subject> SUBJECTS = List.of(
            // M21 (issue #1) adds the corner and M22 (issue #2) the junction, which both of these blocks show: the
            // rails decide where the warehouse goes, the machine is what bends and turns on them. M33 (issue #14) adds
            // the two cranes that share one warehouse.
            new Subject("crane", WareworksBlocks.STACKER_CRANE, 4),
            new Subject("rail", WareworksBlocks.WAREHOUSE_RAIL, 4),
            // Issue #64: the crane door's one scene, shown by both of its blocks.
            new Subject(DOOR_SILL_LABEL, WareworksBlocks.CRANE_DOOR_SILL, 1),
            new Subject(CRANE_DOOR_LABEL, WareworksBlocks.CRANE_DOOR, 1),
            new Subject("controller", WareworksBlocks.WAREHOUSE_CONTROLLER, 2),
            new Subject("interface", WareworksBlocks.WAREHOUSE_INTERFACE, 3),
            // M26 (issue #18) adds the package door, which both stations show: it is the same Packager on either side
            // of the warehouse, and which station its back touches is what decides the direction. Issue #40 adds
            // package mode, which the input and the terminal show.
            new Subject("input", WareworksBlocks.WAREHOUSE_INPUT, 3),
            // M17: retrieving, plus the two port scenes (the second of which the keeper shows as well). M18 adds the
            // third direction, which the production station shows as well, and M26 the package door. M27 (issue #18,
            // second half) adds ordering to a door, which the terminal shows as well.
            new Subject("output", WareworksBlocks.WAREHOUSE_OUTPUT, 6),
            // Issue #77: the two fluid stations, each with its one scene of its own.
            new Subject("fluid-intake", WareworksBlocks.FLUID_INTAKE, 1),
            new Subject("fluid-output", WareworksBlocks.FLUID_OUTPUT, 1),
            // ADR-095: the Fluid Filling Station, with its one scene of its own.
            new Subject("fluid-filling-station", WareworksBlocks.FLUID_FILLING_STATION, 1),
            // M20 (issue #4) adds the chain, which both of these blocks show: the plan is made by a click at a
            // terminal and run at the stations.
            // M30 (issue #21) adds the fluid bay scene to the terminal as well: a player holding a stocked
            // warehouse looks for a fluid row and finds buckets, and that scene is where the answer is.
            // M27 (issue #18, second half) adds ordering to a door: the door is chosen at the terminal and is the
            // output, so both blocks show it.
            // M31 (issue #21) adds asking for fluid, which the terminal shows beside both fluid bays, and issue #40
            // package mode, which it shows beside the input.
            new Subject("terminal", WareworksBlocks.WAREHOUSE_TERMINAL, 7),
            // Issue #34 adds the Crafter Feeder scene, which the station shows as well: the feeder is its machine.
            // ADR-085 adds both Recipe Selector scenes, which the station shows as well: they set its machine.
            new Subject("production", WareworksBlocks.WAREHOUSE_PRODUCTION, 7),
            new Subject("feeder", WareworksBlocks.WAREHOUSE_CRAFTER_FEEDER, 1),
            new Subject("selector", WareworksBlocks.RECIPE_SELECTOR, 1),
            new Subject("ender-selector", WareworksBlocks.ENDER_RECIPE_SELECTOR, 1),
            new Subject("keeper", WareworksBlocks.WAREHOUSE_STOCK_KEEPER, 3),
            // M28 (issue #20): all three tiers carry the same three scenes, and all three are toured rather than only
            // the wooden one. The tier is the block, so three registrations can be lost independently — and the tour
            // is also the only check that each tier's own Ponder entry opens at all.
            new Subject("bay-wood", WareworksBlocks.RACK_BAY_WOOD, 3),
            new Subject("bay-andesite", WareworksBlocks.RACK_BAY_ANDESITE, 3),
            new Subject("bay-brass", WareworksBlocks.RACK_BAY_BRASS, 3),
            // M30 (issue #21): one scene for both fluid bays, and both are toured for the rack bays' own reason — the
            // tier is the block, so two registrations can be lost independently. M31 adds the second scene, asking
            // the warehouse for the fluid.
            new Subject("tank-copper", WareworksBlocks.FLUID_BAY_COPPER, 2),
            new Subject("tank-brass", WareworksBlocks.FLUID_BAY_BRASS, 2),
            // Issue #37: the hand truck is an item, not a block, and has its one scene of its own.
            new Subject("hand-truck", WareworksItems.HAND_TRUCK, 1),
            // ADR-083: the two rack upgrade kits open the rack wall scene, whose closing beat upgrades a column bottom
            // up. The fluid kit has no scene: no fluid scene shows the column rule, and its tooltip says it.
            new Subject("kit-andesite", WareworksItems.RACK_UPGRADE_KIT_ANDESITE, 1),
            new Subject("kit-brass", WareworksItems.RACK_UPGRADE_KIT_BRASS, 1),
            // Issue #45: the Schematicannon Requester has its one scene of its own, a cannon fed from the warehouse.
            new Subject("requester", WareworksBlocks.SCHEMATICANNON_REQUESTER, 1),
            // Issue #59: the List Desk has its one scene of its own, a list written onto a clipboard.
            new Subject("list-desk", WareworksBlocks.LIST_DESK, 1),
            // Issue #65: the Crane Beacon is an item and has its one scene of its own, the crane's lamps and beacon.
            new Subject("crane-beacon", WareworksItems.CRANE_BEACON, 1),
            // Issue #70: the Crane Fluid Tank is an item and has its one scene of its own, a fluid carried in the tank.
            new Subject("crane-fluid-tank", WareworksItems.CRANE_FLUID_TANK, 1));

    @Override
    public String name() {
        return NAME;
    }

    /**
     * Ponder only needs a client level to exist ({@code new PonderLevel(BlockPos.ZERO, minecraft.level)}), so the
     * scenario builds nothing. It only records an origin, because camera views and the scenario contract expect one.
     */
    @Override
    public void setup(VisualScript script) {
        script.server("ponder: remember the scene origin", PonderVisualScenario::rememberOrigin);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        if (pass == VisualPass.FLYWHEEL) {
            for (Subject subject : SUBJECTS)
                tour(script, subject, MOMENT_PERCENT, MOMENT_LABEL);
            return;
        }
        // Ponder always renders through block entity renderers, never through Flywheel: one shot shows it is identical.
        tour(script, SUBJECTS.getFirst(), new int[] {MOMENT_PERCENT[1]}, new String[] {MOMENT_LABEL[1]});
    }

    @Override
    public String status(VisualContext context) {
        return activeUi(context).map(ui -> {
            PonderScene scene = ui.getActiveScene();
            return String.format(Locale.ROOT, "scene=%s t=%d/%d", scene.getId(), scene.getCurrentTime(),
                    scene.getTotalTime());
        }).orElse("scene=none");
    }

    // --- tour ---------------------------------------------------------------------------------------------------------

    /** Opens the subject's scenes and shoots every scene at every moment, then closes the screen again. */
    private void tour(VisualScript script, Subject subject, int[] percents, String[] labels) {
        script.client("ponder: open the scenes of " + subject.label(), context -> open(context, subject))
                .until("ponder: the Ponder screen of " + subject.label() + " is shown",
                        context -> activeUi(context).isPresent(), OPEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);

        for (int sceneIndex = 0; sceneIndex < subject.expectedScenes(); sceneIndex++) {
            if (sceneIndex > 0) {
                int expected = sceneIndex;
                script.client("ponder: go to scene " + expected + " of " + subject.label(),
                                context -> advance(context, subject, expected))
                        .waitTicks(SETTLE_TICKS);
            }
            for (int moment = 0; moment < percents.length; moment++) {
                int percent = percents[moment];
                script.client("ponder: seek " + subject.label() + " scene " + sceneIndex + " to " + percent + "%",
                                context -> seek(context, percent));
                boolean doorCheck = subject.label().equals(CRANE_DOOR_LABEL) && sceneIndex == 0
                        && labels[moment].equals(MOMENT_LABEL[1]);
                if (doorCheck)
                    script.client("ponder: record what the crane door draws from now on",
                            PonderVisualScenario::recordDoorFrames);
                script.waitTicks(SEEK_SETTLE_TICKS)
                        .shot(subject.label() + "-s" + sceneIndex + "-" + labels[moment]);
                if (doorCheck)
                    script.client("ponder: check the crane door drew open for the scene's crane",
                            PonderVisualScenario::checkDoorOpen);
            }
        }
        if (subject.label().equals(CRANE_BEACON_LABEL) && percents.length == MOMENT_PERCENT.length)
            script.client("ponder: check the crane beacon scene shows every lamp state",
                    PonderVisualScenario::checkLampStates);

        script.client("ponder: close the scenes of " + subject.label(),
                        context -> context.minecraft().setScreen(null))
                .until("ponder: the Ponder screen is closed", context -> context.minecraft().screen == null,
                        OPEN_TIMEOUT_TICKS);
    }

    // --- client actions -----------------------------------------------------------------------------------------------

    /** Checks the registration and opens the Ponder UI, which compiles and starts the subject's scenes. */
    private static void open(VisualContext context, Subject subject) {
        ResourceLocation id = subject.id();
        SceneRegistryAccess scenes = PonderIndex.getSceneAccess();
        if (!scenes.doScenesExistForId(id))
            throw new VisualTestException("no Ponder scenes are registered for " + id);
        long registered = scenes.getRegisteredEntries().stream().filter(entry -> entry.getKey().equals(id)).count();
        if (registered != subject.expectedScenes())
            throw new VisualTestException("expected " + subject.expectedScenes() + " Ponder scenes for " + id
                    + ", but " + registered + " are registered");
        LOGGER.info(PREFIX + "ponder: opening {} ({} scenes)", id, registered);
        // Compiling runs every storyboard against a real PonderLevel; a broken scene throws out of here.
        context.minecraft().setScreen(PonderUI.of(id));
    }

    /** Scrolls to the next scene; {@code mouseScrolled} returns false when there is none. */
    private static void advance(VisualContext context, Subject subject, int expectedIndex) {
        PonderUI ui = requireUi(context);
        if (!ui.mouseScrolled(0.0, 0.0, 0.0, 1.0))
            throw new VisualTestException("Ponder scene " + expectedIndex + " of " + subject.label()
                    + " is missing: the UI would not scroll past scene " + (expectedIndex - 1));
        LOGGER.info(PREFIX + "ponder: {} scene {} is {}", subject.label(), expectedIndex, ui.getActiveScene().getId());
    }

    /** Fast-forwards the active scene to {@code percent} of its total time. */
    private static void seek(VisualContext context, int percent) {
        PonderUI ui = requireUi(context);
        PonderScene scene = ui.getActiveScene();
        int total = scene.getTotalTime();
        if (total <= 0)
            throw new VisualTestException("Ponder scene " + scene.getId() + " has no length; it schedules no idle()");
        ui.seekToTime(Math.max(1, total * percent / 100));
        LOGGER.info(PREFIX + "ponder: {} at {}/{} ticks", scene.getId(), scene.getCurrentTime(), total);
    }

    /** The scene's crane door blocks; Ponder may replace them, so they are looked up again at every step. */
    private static List<CraneDoorBlockEntity> doorBlocks(VisualContext context) {
        PonderLevel world = requireUi(context).getActiveScene().getWorld();
        List<CraneDoorBlockEntity> doors = new ArrayList<>();
        for (BlockEntity blockEntity : world.getBlockEntities())
            if (blockEntity instanceof CraneDoorBlockEntity door)
                doors.add(door);
        if (doors.isEmpty())
            throw new VisualTestException("the crane door scene has no crane door block at "
                    + requireUi(context).getActiveScene().getCurrentTime() + " ticks");
        return doors;
    }

    /** Starts the draw records of every door block, so the frames after the seek are kept. */
    private static void recordDoorFrames(VisualContext context) {
        doorBlocks(context).forEach(CraneDoorBlockEntity::resetDrawn);
    }

    /**
     * The lead of the scene's door stack must have drawn at least one frame fully open since the seek: the scene's
     * crane stands in the door cell at this moment, and a Ponder level never calls {@code onLoad} on its block
     * entities, so this is the check that the door finds a Ponder crane at all.
     */
    private static void checkDoorOpen(VisualContext context) {
        StringBuilder seen = new StringBuilder();
        boolean open = false;
        for (CraneDoorBlockEntity door : doorBlocks(context)) {
            if (!door.isLead())
                continue;
            List<CraneDoorBlockEntity.DrawnFrame> frames = door.drawnSinceReset();
            double most = frames.stream().mapToDouble(CraneDoorBlockEntity.DrawnFrame::displayed).max().orElse(-1.0);
            open |= most >= FULLY_OPEN;
            seen.append(String.format(Locale.ROOT, "lead %s height %d: %d frame(s), most open %.3f; ",
                    door.getBlockPos().toShortString(), door.stackHeight(), door.drawnCountSinceReset(), most));
        }
        if (!open)
            throw new VisualTestException("ponder: the crane door drew no fully open frame for the scene's crane: "
                    + seen);
        LOGGER.info(PREFIX + "ponder: CHECK PASS crane door open for the scene's crane ({})", seen.toString().trim());
    }

    /**
     * Sweeps the crane beacon scene from its start to its end and samples the scene's crane every
     * {@value #LAMP_SWEEP_STEP} ticks: the status lamp must show READY, WORKING, DARK and FAULT, the beacon must be
     * fitted while DARK and while FAULT, it must be out at some moment after it was first fitted (the wrench), and the
     * scene must end with a dyed beacon. A Ponder level runs no crane execution, so DARK and FAULT come only from the
     * scene's shown pauses; this is the check that they reach the lamp.
     */
    private static void checkLampStates(VisualContext context) {
        PonderUI ui = requireUi(context);
        PonderScene scene = ui.getActiveScene();
        int total = scene.getTotalTime();
        EnumMap<CraneLampState, Integer> firstSeen = new EnumMap<>(CraneLampState.class);
        boolean darkWithBeacon = false;
        boolean faultWithBeacon = false;
        boolean fitted = false;
        boolean takenOut = false;
        int lastColor = -1;
        ui.seekToTime(1);
        for (int time = 1; time <= total; time += LAMP_SWEEP_STEP) {
            if (scene.getCurrentTime() < time)
                scene.seekToTime(time);
            StackerCraneBlockEntity crane = sceneCrane(scene);
            CraneLampState state = crane.lampState();
            firstSeen.putIfAbsent(state, time);
            boolean hasBeacon = !crane.beacon().isEmpty();
            darkWithBeacon |= state == CraneLampState.DARK && hasBeacon;
            faultWithBeacon |= state == CraneLampState.FAULT && hasBeacon;
            takenOut |= fitted && !hasBeacon;
            fitted |= hasBeacon;
            lastColor = hasBeacon ? CraneBeaconItem.colorOf(crane.beacon()) : -1;
        }
        String seen = String.format(Locale.ROOT, "first seen %s, dark with beacon %b, fault with beacon %b, "
                + "taken out %b, last colour %06X", firstSeen, darkWithBeacon, faultWithBeacon, takenOut, lastColor);
        if (firstSeen.size() != CraneLampState.values().length || !darkWithBeacon || !faultWithBeacon || !takenOut
                || lastColor == -1 || lastColor == CraneBeaconItem.DEFAULT_COLOR)
            throw new VisualTestException("ponder: the crane beacon scene does not show every lamp state: " + seen);
        LOGGER.info(PREFIX + "ponder: CHECK PASS crane beacon scene shows every lamp state ({})", seen);
    }

    /** The one crane of a Ponder scene; Ponder may replace its block entity, so it is looked up at every sample. */
    private static StackerCraneBlockEntity sceneCrane(PonderScene scene) {
        StackerCraneBlockEntity found = null;
        for (BlockEntity blockEntity : scene.getWorld().getBlockEntities()) {
            if (blockEntity instanceof StackerCraneBlockEntity crane) {
                if (found != null)
                    throw new VisualTestException("the scene " + scene.getId() + " has more than one crane");
                found = crane;
            }
        }
        if (found == null)
            throw new VisualTestException("the scene " + scene.getId() + " has no crane at "
                    + scene.getCurrentTime() + " ticks");
        return found;
    }

    private static Optional<PonderUI> activeUi(VisualContext context) {
        return context.minecraft().screen instanceof PonderUI ui ? Optional.of(ui) : Optional.empty();
    }

    private static PonderUI requireUi(VisualContext context) {
        return activeUi(context).orElseThrow(() -> new VisualTestException("no Ponder screen is open"));
    }

    // --- server actions -----------------------------------------------------------------------------------------------

    private static void rememberOrigin(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        context.setOrigin(new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0));
    }
}
