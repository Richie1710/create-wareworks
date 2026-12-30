package dev.wareworks.client.ponder.scenes;

import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dev.wareworks.client.render.CraneModelLayout;
import dev.wareworks.client.render.FillAnimation;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.content.station.FluidFillingStationBlockEntity.FillRecord;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.storage.FluidBayTier;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

/**
 * Ponder scenes of the fluid stations (issue #77, ADR-094, ADR-095): the Fluid Intake, where a player's pipe fills a
 * buffer that a tank crane empties into a Fluid Bay, the Fluid Output, where a redstone pulse orders an amount that a
 * tank crane pours in for the player's pump, and the Fluid Filling Station, where a tank crane fills the player's own
 * containers.
 * <p>
 * <b>Client poses only.</b> A {@code PonderLevel} runs no crane execution, so the crane's tank is shown with
 * {@code StackerCraneBlockEntity#showClientTank} (never the server-only {@code setTankContent}) and stepped by the
 * scene, and the bay is filled or drained in the same steps, so the two always add up. Neither station draws its own
 * tanks, so what they hold is told by the texts. The output's filter is set through its behaviour, whose callback does
 * nothing off a server; its amount box keeps the default of 1000 mB.
 * <p>
 * Stage: the wide aisle ({@link PonderAisle#WIDE}) as in the Crane Fluid Tank scene: the bay on the {@link Side#RIGHT}
 * rack plane, the station on the {@link Side#LEFT} one with the player's plumbing behind it, the view turned so the
 * tank on the crane's chassis faces the camera.
 * <p>
 * The storyboards also run during lang datagen without a level, so nothing here reads the level outside instruction
 * callbacks; the order of the {@code .text(...)} calls defines the {@code text_n} keys.
 */
public final class FluidStationScenes {
    private static final int TEXT_TICKS = 70;
    private static final int TEXT_IDLE = 80;
    private static final int FADE_IDLE = 15;
    private static final int CONTROL_TICKS = 40;
    private static final int CONTROL_LEAD = 10;
    /** Aisle positions of the Fluid Bay (RIGHT) and the fluid station (LEFT). */
    private static final int BAY_POSITION = 2;
    private static final int STATION_POSITION = 5;
    /** What one trip moves: one intake buffer or one tank, the 4000 mB both hold. */
    private static final int TRIP_MB = 4000;
    /** What one pulse orders at the output's default amount. */
    private static final int PULSE_MB = 1000;
    /** What the bay holds at the start, so it still reads as a level after every trip. */
    private static final int BAY_MB = 16 * FluidBayTier.MILLIBUCKETS_PER_BUCKET;
    /** What the player's tank behind the intake holds. */
    private static final int SOURCE_MB = 8000;
    /** Steps the tank's level rises and falls in, and the ticks of each step. */
    private static final int TRANSFER_STEPS = 10;
    private static final int STEP_TICKS = 4;
    /** The filling station scene: three buckets, one trip of 3000 mB. */
    private static final int FILL_CONTAINERS = 3;
    private static final int BUCKET_MB = FluidBayTier.MILLIBUCKETS_PER_BUCKET;
    private static final int FILL_MB = FILL_CONTAINERS * BUCKET_MB;
    /** The tick of a fill cycle shown while the stream runs (the stream is widest half-way) and once it is full. */
    private static final int STREAM_SHOWN_TICK = FillAnimation.STREAM_TICKS / 2;
    private static final int FILLED_SHOWN_TICK = FillAnimation.STREAM_TICKS + 2;
    /** Scene ticks each container is shown under its stream, then filled. */
    private static final int STREAM_IDLE = 20;
    private static final int FILLED_IDLE = 10;
    /** Degrees the view turns at the start, as in the Crane Fluid Tank scene. */
    private static final float CAMERA_TURN = 90.0F;

    private FluidStationScenes() {
    }

    /** The Fluid Intake: a pipe fills it, a tank crane empties it into a bay, one fluid at a time. */
    public static void intake(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("fluid_intake", "The Fluid Intake");
        PonderAisle aisle = PonderAisle.WIDE;
        scene.configureBasePlate(0, 0, aisle.plateSize());
        scene.scaleSceneView(0.9f);

        BlockPos dock = aisle.dock(util);
        BlockPos bay = aisle.rack(util, BAY_POSITION, 0, Side.RIGHT);
        BlockPos intake = aisle.rack(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos pump = aisle.inventory(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos pipe = pump.relative(Direction.NORTH);
        BlockPos source = pipe.relative(Direction.NORTH);

        // --- the stage, all of it while the positions are still hidden ----------------------------------------------
        aisle.placeAisle(scene, util);
        placeStation(scene, intake, WareworksBlocks.FLUID_INTAKE.getDefaultState());
        placeBay(scene, bay);
        // The player's tank, a pipe and a pump pushing south into the intake's back. Both pipe ends are written: a
        // PonderLevel runs no neighbour updates (FluidBayScenes does the same).
        scene.world().setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.SOUTH), false);
        scene.world().setBlock(pipe, AllBlocks.FLUID_PIPE.getDefaultState()
                .setValue(PipeBlock.NORTH, true)
                .setValue(PipeBlock.SOUTH, true), false);
        scene.world().setBlock(source, AllBlocks.FLUID_TANK.getDefaultState(), false);
        scene.world().modifyBlockEntity(source, FluidTankBlockEntity.class, be -> be.getTankInventory()
                .fill(new FluidStack(Fluids.WATER, SOURCE_MB), FluidAction.EXECUTE));
        // setKineticSpeed round-trips block entity NBT, which would overwrite a scripted pose or tank.
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);

        Selection aisleLine = aisleLine(aisle, util);
        Selection plumbing = util.select().position(pump).add(util.select().position(pipe))
                .add(util.select().position(source));
        Vec3 tank = tankOf(dock);
        FluidKey water = FluidKey.of(Fluids.WATER);
        ItemStack tankItem = WareworksItems.CRANE_FLUID_TANK.asStack();

        scene.rotateCameraY(CAMERA_TURN);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(aisleLine, Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(bay).add(util.select().position(intake)), Direction.DOWN);
        scene.idle(FADE_IDLE);
        showTank(scene, dock, tankItem, Optional.empty(), 0);

        // --- 1. the block, and the pipe that fills it ---------------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("A Fluid Intake stands in the rack wall facing the aisle, like a Warehouse Input for fluids")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(intake));
        scene.idle(TEXT_IDLE);

        scene.world().showSection(plumbing, Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.overlay().showOutline(PonderPalette.GREEN, "plumbing", plumbing, TEXT_TICKS);
        scene.overlay().showText(TEXT_TICKS)
                .text("Pipes and pumps fill it on any face but the aisle one, up to 4000 mB of any fluid with a bucket")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(pipe));
        scene.idle(TEXT_IDLE);

        // --- 2. the crane pumps it empty ----------------------------------------------------------------------------
        CraneScript crane = CraneScript.parkedAt(scene, dock);
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(STATION_POSITION, 0, LocationKind.FLUID_INPUT.armStroke(), Side.LEFT),
                CranePhase.EXTEND_SOURCE);
        scene.overlay().showText(TEXT_TICKS)
                .text("A crane with a Crane Fluid Tank pumps the intake empty, taking whatever has come in by then")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(tank);
        crane.show(CranePhase.PICK);
        for (int step = 1; step <= TRANSFER_STEPS; step++) {
            showTank(scene, dock, tankItem, Optional.of(water), TRIP_MB * step / TRANSFER_STEPS);
            scene.idle(STEP_TICKS);
        }
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.RETRACT_SOURCE);

        // --- 3. and pours it into a bay of that fluid ---------------------------------------------------------------
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(BAY_POSITION, 0, LocationKind.STORAGE.armStroke(), Side.RIGHT),
                CranePhase.EXTEND_TARGET);
        scene.overlay().showText(TEXT_TICKS)
                .text("It carries the fluid to a Fluid Bay that holds or accepts it, and the bay's level rises")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(bay));
        crane.show(CranePhase.DROP);
        pourInto(scene, dock, bay, tankItem, water);
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);

        // --- 4. one fluid at a time ---------------------------------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("One fluid at a time: another fluid waits in its pipe until the crane has emptied the intake")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(util.vector().topOf(pump));
        scene.idle(TEXT_IDLE);

        // --- 5. the keeper's maximum --------------------------------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("A Stock Keeper's maximum for the fluid holds the crane back: the intake fills up and the pipe "
                        + "waits")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(util.vector().topOf(intake));
        scene.idle(TEXT_IDLE);

        scene.markAsFinished();
    }

    /** The Fluid Output: filter, amount, a pulse, the pour, the player's pump, the stock tank and a filter change. */
    public static void output(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("fluid_output", "The Fluid Output");
        PonderAisle aisle = PonderAisle.WIDE;
        scene.configureBasePlate(0, 0, aisle.plateSize());
        scene.scaleSceneView(0.9f);

        BlockPos dock = aisle.dock(util);
        BlockPos bay = aisle.rack(util, BAY_POSITION, 0, Side.RIGHT);
        BlockPos output = aisle.rack(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos lever = aisle.rack(util, STATION_POSITION + 1, 0, Side.LEFT);
        BlockPos pump = aisle.inventory(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos pipe = pump.relative(Direction.NORTH);
        BlockPos basin = pipe.relative(Direction.WEST);
        BlockPos mixer = basin.above(2);

        // --- the stage, all of it while the positions are still hidden ----------------------------------------------
        aisle.placeAisle(scene, util);
        placeStation(scene, output, WareworksBlocks.FLUID_OUTPUT.getDefaultState());
        placeBay(scene, bay);
        // A lever on the output's free side: on top it would cover the filter and amount boxes a player reads there.
        scene.world().setBlock(lever, Blocks.LEVER.defaultBlockState()
                .setValue(LeverBlock.FACE, AttachFace.WALL)
                .setValue(LeverBlock.FACING, Direction.EAST), false);
        // The pump on the output's back, pulling from its released tank north into a pipe that turns west into the
        // Basin's side, as behind the production station in the Crane Fluid Tank scene.
        scene.world().setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH), false);
        scene.world().setBlock(pipe, AllBlocks.FLUID_PIPE.getDefaultState()
                .setValue(PipeBlock.SOUTH, true)
                .setValue(PipeBlock.WEST, true), false);
        scene.world().setBlock(basin, AllBlocks.BASIN.getDefaultState(), false);
        scene.world().setBlock(mixer, AllBlocks.MECHANICAL_MIXER.getDefaultState(), false);
        // setKineticSpeed round-trips block entity NBT, which would overwrite a scripted pose or tank.
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);

        Selection aisleLine = aisleLine(aisle, util);
        Selection machine = util.select().position(pump).add(util.select().position(pipe))
                .add(util.select().position(basin)).add(util.select().position(mixer));
        Selection leverSelection = util.select().position(lever);
        Vec3 tank = tankOf(dock);
        Vec3 outputTop = util.vector().topOf(output);
        FluidKey water = FluidKey.of(Fluids.WATER);
        ItemStack tankItem = WareworksItems.CRANE_FLUID_TANK.asStack();

        scene.rotateCameraY(CAMERA_TURN);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(aisleLine, Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(bay).add(util.select().position(output)), Direction.DOWN);
        scene.idle(FADE_IDLE);
        showTank(scene, dock, tankItem, Optional.empty(), 0);

        // --- 1. the filter ------------------------------------------------------------------------------------------
        scene.overlay().showControls(outputTop, Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(new ItemStack(Items.WATER_BUCKET));
        scene.idle(CONTROL_LEAD);
        setFilter(scene, output, new ItemStack(Items.WATER_BUCKET));
        scene.overlay().showText(TEXT_TICKS)
                .text("A Fluid Output hands fluid out without buckets: click its filter with a bucket or another "
                        + "filled container")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(outputTop);
        scene.idle(TEXT_IDLE);

        // --- 2. the amount ------------------------------------------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("Hold use on the small box to set what one pulse orders: 1 to 4000 mB, 1000 at first")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(outputTop);
        scene.idle(TEXT_IDLE);

        // --- 3. a pulse, and the crane pours ------------------------------------------------------------------------
        scene.world().showSection(leverSelection, Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.world().toggleRedstonePower(leverSelection);
        scene.effects().indicateRedstone(lever);
        scene.overlay().showText(TEXT_TICKS)
                .text("Each redstone pulse orders that amount once")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(util.vector().centerOf(lever));
        scene.idle(TEXT_IDLE);
        scene.world().toggleRedstonePower(leverSelection);

        CraneScript crane = CraneScript.parkedAt(scene, dock);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(BAY_POSITION, 0, LocationKind.STORAGE.armStroke(), Side.RIGHT),
                CranePhase.EXTEND_SOURCE);
        crane.show(CranePhase.PICK);
        pumpFrom(scene, dock, bay, tankItem, water, PULSE_MB);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_SOURCE);
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(STATION_POSITION, 0, LocationKind.FLUID_OUTPUT.armStroke(), Side.LEFT),
                CranePhase.EXTEND_TARGET);
        scene.overlay().showText(TEXT_TICKS)
                .text("A crane with a Crane Fluid Tank pumps it from a Fluid Bay and pours it into the output")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(tank);
        crane.show(CranePhase.DROP);
        for (int step = TRANSFER_STEPS - 1; step >= 0; step--) {
            int held = PULSE_MB * step / TRANSFER_STEPS;
            showTank(scene, dock, tankItem, held == 0 ? Optional.empty() : Optional.of(water), held);
            scene.idle(STEP_TICKS);
        }
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);

        // --- 4. the player's pump draws it off ----------------------------------------------------------------------
        scene.world().showSection(machine, Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.overlay().showOutline(PonderPalette.GREEN, "machine", machine, TEXT_TICKS);
        scene.overlay().showText(TEXT_TICKS)
                .text("Your pump draws it off on any face but the aisle one, here into the Basin under a Mixer")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(pump, Direction.NORTH));
        scene.idle(TEXT_IDLE);

        // --- 5. a stock tank ----------------------------------------------------------------------------------------
        scene.overlay().showControls(outputTop, Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(tankItem);
        scene.idle(CONTROL_LEAD);
        scene.overlay().showText(TEXT_TICKS)
                .text("Fit a Crane Fluid Tank into the output and it keeps 4000 mB in stock, so a pulse is served at "
                        + "once")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(outputTop);
        scene.idle(TEXT_IDLE);

        // --- 6. a filter change sends the rest back -----------------------------------------------------------------
        scene.overlay().showControls(outputTop, Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(new ItemStack(Items.LAVA_BUCKET));
        scene.idle(CONTROL_LEAD);
        setFilter(scene, output, new ItemStack(Items.LAVA_BUCKET));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(STATION_POSITION, 0, LocationKind.FLUID_OUTPUT.armStroke(), Side.LEFT),
                CranePhase.EXTEND_SOURCE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Change the filter and the crane first takes the old fluid back into storage, then the new one "
                        + "comes")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(outputTop);
        crane.show(CranePhase.PICK);
        for (int step = 1; step <= TRANSFER_STEPS; step++) {
            showTank(scene, dock, tankItem, Optional.of(water), TRIP_MB * step / TRANSFER_STEPS);
            scene.idle(STEP_TICKS);
        }
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.RETRACT_SOURCE);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(BAY_POSITION, 0, LocationKind.STORAGE.armStroke(), Side.RIGHT),
                CranePhase.EXTEND_TARGET);
        crane.show(CranePhase.DROP);
        pourInto(scene, dock, bay, tankItem, water);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);
        scene.idle(FADE_IDLE);

        // --- 7. the make option on the filter box's board (issue #84, ADR-098) --------------------------------------
        scene.overlay().showControls(outputTop, Pointing.DOWN, CONTROL_TICKS)
                .rightClick();
        scene.idle(CONTROL_LEAD);
        scene.overlay().showText(TEXT_TICKS)
                .text("Hold use on the filter box to choose: from stock only, or from stock, else make it with a "
                        + "pattern")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(outputTop);
        scene.idle(TEXT_IDLE);

        scene.markAsFinished();
    }

    /**
     * The Fluid Filling Station (ADR-095): the screen, the player's own containers, a tank crane that brings exactly
     * what they need, the stream into each container, and the filled ones waiting in the output slot.
     * <p>
     * The station has no tank and a {@code PonderLevel} runs no pour, so the container on the grate and the stream are
     * client poses ({@code FluidFillingStationBlockEntity#showClientFill}) timed against the level's game time. That clock
     * stands still only while the Ponder screen pauses a single-player game; in multiplayer each pose plays on for its
     * idle, so the grate is cleared once every container is filled.
     */
    public static void filling(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("fluid_filling_station", "The Fluid Filling Station");
        PonderAisle aisle = PonderAisle.WIDE;
        scene.configureBasePlate(0, 0, aisle.plateSize());
        scene.scaleSceneView(0.9f);

        BlockPos dock = aisle.dock(util);
        BlockPos bay = aisle.rack(util, BAY_POSITION, 0, Side.RIGHT);
        BlockPos station = aisle.rack(util, STATION_POSITION, 0, Side.LEFT);

        // --- the stage, all of it while the positions are still hidden ----------------------------------------------
        aisle.placeAisle(scene, util);
        placeStation(scene, station, WareworksBlocks.FLUID_FILLING_STATION.getDefaultState());
        placeBay(scene, bay);
        // setKineticSpeed round-trips block entity NBT, which would overwrite a scripted pose or tank.
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);

        Selection aisleLine = aisleLine(aisle, util);
        Vec3 tank = tankOf(dock);
        Vec3 stationTop = util.vector().topOf(station);
        Vec3 grate = util.vector().blockSurface(station, PonderAisle.outward(Side.LEFT));
        FluidKey water = FluidKey.of(Fluids.WATER);
        ItemStack tankItem = WareworksItems.CRANE_FLUID_TANK.asStack();
        ItemStack bucket = new ItemStack(Items.BUCKET);
        ItemStack waterBucket = new ItemStack(Items.WATER_BUCKET);

        scene.rotateCameraY(CAMERA_TURN);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(aisleLine, Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(bay).add(util.select().position(station)), Direction.DOWN);
        scene.idle(FADE_IDLE);
        showTank(scene, dock, tankItem, Optional.empty(), 0);

        // --- 1. the block ---------------------------------------------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("A Fluid Filling Station fills your own buckets and bottles from the warehouse's fluid stock")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(stationTop);
        scene.idle(TEXT_IDLE);

        // --- 2. the screen: the fluid and the containers --------------------------------------------------------------
        scene.overlay().showControls(stationTop, Pointing.DOWN, CONTROL_TICKS).rightClick();
        scene.idle(CONTROL_LEAD);
        scene.overlay().showText(TEXT_TICKS)
                .text("Right-click it to open its screen: pick a fluid from the stock and put empty containers into "
                        + "the left slot")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(stationTop);
        scene.idle(TEXT_IDLE);
        showFill(scene, station, bucket, FillRecord.NONE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Buckets, bottles and anything a Spout can fill, one kind of container at a time")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(grate);
        scene.idle(TEXT_IDLE);

        // --- 3. a tank crane brings exactly what they need ------------------------------------------------------------
        CraneScript crane = CraneScript.parkedAt(scene, dock);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(BAY_POSITION, 0, LocationKind.STORAGE.armStroke(), Side.RIGHT),
                CranePhase.EXTEND_SOURCE);
        crane.show(CranePhase.PICK);
        scene.overlay().showText(TEXT_TICKS)
                .text("A crane with a Crane Fluid Tank pumps exactly what the waiting containers need, up to 4000 mB "
                        + "a trip")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(tank);
        pumpFrom(scene, dock, bay, tankItem, water, FILL_MB);
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_SOURCE);
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(STATION_POSITION, 0, LocationKind.FLUID_OUTPUT.armStroke(), Side.LEFT),
                CranePhase.EXTEND_TARGET);

        // --- 4. the pour: one container after the other under the nozzle ----------------------------------------------
        crane.show(CranePhase.DROP);
        scene.overlay().showText(TEXT_TICKS)
                .text("It pours into the station, which fills one whole container after the other under its nozzle")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(grate);
        for (int container = 0; container < FILL_CONTAINERS; container++) {
            int cycle = container * FillAnimation.CYCLE_TICKS;
            showPour(scene, station, bucket, cycle + STREAM_SHOWN_TICK, waterBucket, water);
            scene.idle(STREAM_IDLE);
            int held = FILL_MB - (container + 1) * BUCKET_MB;
            showTank(scene, dock, tankItem, held == 0 ? Optional.empty() : Optional.of(water), held);
            showPour(scene, station, bucket, cycle + FILLED_SHOWN_TICK, waterBucket, water);
            scene.idle(FILLED_IDLE);
        }
        // Every container is filled: clear the grate, or in multiplayer (where the game clock keeps running under the
        // Ponder screen) the record would run out and an empty bucket would stand there again.
        showFill(scene, station, ItemStack.EMPTY, FillRecord.NONE);
        scene.idle(Math.max(0, TEXT_IDLE - FILL_CONTAINERS * (STREAM_IDLE + FILLED_IDLE)));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);

        // --- 5. the filled containers wait in the output slot ---------------------------------------------------------
        scene.overlay().showText(TEXT_TICKS)
                .text("The filled containers wait in the right slot; funnels and hoppers can fill and empty the "
                        + "station on any face but the aisle one")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(grate);
        scene.idle(TEXT_IDLE);

        // --- 6. what stops it -------------------------------------------------------------------------------------------
        showFill(scene, station, ItemStack.EMPTY, FillRecord.NONE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Without a tank crane or enough of the fluid in stock, the screen and the goggles say why in red")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(stationTop);
        scene.idle(TEXT_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Pick another fluid while a crane is on its way and it takes its load back to a bay")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(stationTop);
        scene.idle(TEXT_IDLE);

        scene.markAsFinished();
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    /** A fluid station facing the aisle from the {@link Side#LEFT} rack plane. */
    private static void placeStation(CreateSceneBuilder scene, BlockPos pos, BlockState state) {
        scene.world().setBlock(pos, state.setValue(HorizontalDirectionalBlock.FACING,
                PonderAisle.outward(Side.LEFT).getOpposite()), false);
    }

    /** A copper Fluid Bay of water on the {@link Side#RIGHT} rack plane. */
    private static void placeBay(CreateSceneBuilder scene, BlockPos bay) {
        scene.world().setBlock(bay, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(HorizontalDirectionalBlock.FACING, PonderAisle.outward(Side.RIGHT)), false);
        scene.world().modifyBlockEntity(bay, FluidBayBlockEntity.class,
                bayEntity -> bayEntity.fill(new FluidStack(Fluids.WATER, BAY_MB), false));
    }

    private static Selection aisleLine(PonderAisle aisle, SceneBuildingUtil util) {
        return util.select().fromTo(aisle.dockX() - 1, PonderAisle.FLOOR_Y, aisle.aisleZ(),
                aisle.lastRailX(), PonderAisle.FLOOR_Y, aisle.aisleZ());
    }

    /** Sets the output's fluid filter on the client; its callback acts only on a server, so nothing else changes. */
    private static void setFilter(CreateSceneBuilder scene, BlockPos output, ItemStack filter) {
        ItemStack shown = filter.copy();
        scene.world().modifyBlockEntity(output, FluidOutputBlockEntity.class,
                station -> station.filterBehaviour().setFilter(shown));
    }

    /** Shows {@code input} on the filling station's grate and {@code fill} as its last pour (a client pose). */
    private static void showFill(CreateSceneBuilder scene, BlockPos station, ItemStack input, FillRecord fill) {
        ItemStack shown = input.copy();
        scene.world().modifyBlockEntity(station, FluidFillingStationBlockEntity.class,
                be -> be.showClientFill(shown, fill));
    }

    /**
     * Shows a pour of {@link #FILL_CONTAINERS} {@code empty} containers into {@code filled} ones, {@code ticksAgo} ticks
     * old when the instruction runs: the record starts that many ticks before the level's game time then, so the
     * renderer draws that tick of the pour (and keeps drawing it while a paused game holds the game time).
     */
    private static void showPour(CreateSceneBuilder scene, BlockPos station, ItemStack empty, int ticksAgo,
            ItemStack filled, FluidKey fluid) {
        ItemStack emptyShown = empty.copy();
        ItemStack filledShown = filled.copy();
        scene.world().modifyBlockEntity(station, FluidFillingStationBlockEntity.class, be -> {
            long now = be.getLevel() == null ? 0L : be.getLevel().getGameTime();
            be.showClientFill(emptyShown, new FillRecord(now - ticksAgo, FILL_CONTAINERS, emptyShown, filledShown,
                    Optional.of(fluid)));
        });
    }

    /** Raises the crane's tank by {@code mb} in steps and drains the bay by the same steps. */
    private static void pumpFrom(CreateSceneBuilder scene, BlockPos dock, BlockPos bay, ItemStack tankItem,
            FluidKey fluid, int mb) {
        int moved = mb / TRANSFER_STEPS;
        for (int step = 1; step <= TRANSFER_STEPS; step++) {
            showTank(scene, dock, tankItem, Optional.of(fluid), mb * step / TRANSFER_STEPS);
            scene.world().modifyBlockEntity(bay, FluidBayBlockEntity.class,
                    bayEntity -> bayEntity.drain(moved, false));
            scene.idle(STEP_TICKS);
        }
    }

    /** Empties a full crane tank ({@link #TRIP_MB}) into the bay in steps. */
    private static void pourInto(CreateSceneBuilder scene, BlockPos dock, BlockPos bay, ItemStack tankItem,
            FluidKey fluid) {
        int moved = TRIP_MB / TRANSFER_STEPS;
        for (int step = TRANSFER_STEPS - 1; step >= 0; step--) {
            int held = TRIP_MB * step / TRANSFER_STEPS;
            showTank(scene, dock, tankItem, held == 0 ? Optional.empty() : Optional.of(fluid), held);
            scene.world().modifyBlockEntity(bay, FluidBayBlockEntity.class,
                    bayEntity -> bayEntity.fill(fluid.toStack(moved), false));
            scene.idle(STEP_TICKS);
        }
    }

    /** Shows {@code tankItem} fitted with {@code millibuckets} of {@code fluid}; an empty stack shows no tank. */
    private static void showTank(CreateSceneBuilder scene, BlockPos dock, ItemStack tankItem,
            Optional<FluidKey> fluid, int millibuckets) {
        ItemStack shown = tankItem.copy();
        scene.world().modifyBlockEntity(dock, StackerCraneBlockEntity.class,
                crane -> crane.showClientTank(shown, fluid, millibuckets));
    }

    /** The centre of the tank on a crane parked on {@code dock}, as {@code CraneTankScenes#tankOf} computes it. */
    private static Vec3 tankOf(BlockPos dock) {
        double pixel = 1.0 / CraneModelLayout.PIXELS_PER_BLOCK;
        double dx = (CraneModelLayout.TANK_MIN_X_PX + CraneModelLayout.TANK_MAX_X_PX) / 2.0 * pixel - 0.5;
        double dz = (CraneModelLayout.TANK_MIN_Z_PX + CraneModelLayout.TANK_MAX_Z_PX) / 2.0 * pixel - 0.5;
        int quarters = Math.floorMod(PonderAisle.AISLE.get2DDataValue() - Direction.NORTH.get2DDataValue(), 4);
        for (int turn = 0; turn < quarters; turn++) {
            double x = -dz;
            dz = dx;
            dx = x;
        }
        double y = (CraneModelLayout.TANK_MIN_Y_PX + CraneModelLayout.TANK_MAX_Y_PX) / 2.0 * pixel;
        return new Vec3(dock.getX() + 0.5 + dx, dock.getY() + y, dock.getZ() + 0.5 + dz);
    }
}
