package dev.wareworks.client.ponder.scenes;

import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dev.wareworks.client.render.CraneModelLayout;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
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
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Ponder scene of the Crane Fluid Tank (issue #70, ADR-093): the tank clicked into the crane dock, the crane pumping
 * water from a Fluid Bay into it, pouring it into a production station, and the player's short machine behind the
 * station (a pump on the station's back, a pipe, a Basin under a Mixer). The closing beat is the wrench: it takes the
 * tank out with its fluid, but not while the crane pumps or pours.
 * <p>
 * <b>Client poses only.</b> A {@code PonderLevel} runs no crane execution, so the tank is shown with
 * {@code StackerCraneBlockEntity#showClientTank} (never the server-only {@code setTankContent}) and its level is
 * stepped by the scene while the crane dwells at the bay and at the station; the bay is drained by the scene in the
 * same steps, so the two always add up. The station's compartments have no picture of their own, so the pour reads
 * from the crane's falling tank.
 * <p>
 * Stage: the wide aisle ({@link PonderAisle#WIDE}); the bay on the {@link Side#RIGHT} rack plane, the station on the
 * {@link Side#LEFT} one with its machine behind it. The view is turned like the crane lights scene's, so the tank on the
 * crane's chassis (on the side the crane drives towards) faces the camera.
 * <p>
 * The storyboard also runs during lang datagen without a level, so nothing here reads the level outside instruction
 * callbacks; the order of the {@code .text(...)} calls defines the {@code text_n} keys.
 */
public final class CraneTankScenes {
    private static final int TEXT_TICKS = 70;
    private static final int TEXT_IDLE = 80;
    private static final int FADE_IDLE = 15;
    private static final int CONTROL_TICKS = 40;
    private static final int CONTROL_LEAD = 10;
    /** Aisle positions of the Fluid Bay (RIGHT) and the production station (LEFT). */
    private static final int BAY_POSITION = 2;
    private static final int STATION_POSITION = 5;
    /** What one trip moves: the room of one station compartment, so pump and pour are the same amount. */
    private static final int TRIP_MB = 2000;
    /** What the bay holds at the start, so it still reads as a level after the trip. */
    private static final int BAY_MB = 12 * FluidBayTier.MILLIBUCKETS_PER_BUCKET;
    /** Steps the tank's level rises and falls in, and the ticks of each step. */
    private static final int TRANSFER_STEPS = 10;
    private static final int STEP_TICKS = 4;
    /** Degrees the view turns at the start, as in the crane lights scene. */
    private static final float CAMERA_TURN = 90.0F;

    private CraneTankScenes() {
    }

    /** The Crane Fluid Tank, from fitting it to the station's machine and the wrench. */
    public static void tank(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("crane_fluid_tank", "The Crane Fluid Tank");
        PonderAisle aisle = PonderAisle.WIDE;
        scene.configureBasePlate(0, 0, aisle.plateSize());
        scene.scaleSceneView(0.9f);

        BlockPos dock = aisle.dock(util);
        BlockPos bay = aisle.rack(util, BAY_POSITION, 0, Side.RIGHT);
        BlockPos station = aisle.rack(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos pump = aisle.inventory(util, STATION_POSITION, 0, Side.LEFT);
        BlockPos pipe = pump.relative(Direction.NORTH);
        BlockPos basin = pipe.relative(Direction.WEST);
        BlockPos mixer = basin.above(2);

        // --- the stage, all of it while the positions are still hidden ----------------------------------------------
        aisle.placeAisle(scene, util);
        aisle.placeProduction(scene, util, STATION_POSITION, 0, Side.LEFT);
        scene.world().setBlock(bay, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(HorizontalDirectionalBlock.FACING, PonderAisle.outward(Side.RIGHT)), false);
        scene.world().modifyBlockEntity(bay, FluidBayBlockEntity.class,
                bayEntity -> bayEntity.fill(new FluidStack(Fluids.WATER, BAY_MB), false));
        // The pump on the station's back, pushing north into a pipe that turns west into the Basin's side. Both pipe
        // ends are written: a PonderLevel runs no neighbour updates (FluidBayScenes does the same).
        scene.world().setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH), false);
        scene.world().setBlock(pipe, AllBlocks.FLUID_PIPE.getDefaultState()
                .setValue(PipeBlock.SOUTH, true)
                .setValue(PipeBlock.WEST, true), false);
        scene.world().setBlock(basin, AllBlocks.BASIN.getDefaultState(), false);
        scene.world().setBlock(mixer, AllBlocks.MECHANICAL_MIXER.getDefaultState(), false);
        // setKineticSpeed round-trips block entity NBT, which would overwrite a scripted pose or tank.
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);

        Selection aisleLine = util.select().fromTo(aisle.dockX() - 1, PonderAisle.FLOOR_Y, aisle.aisleZ(),
                aisle.lastRailX(), PonderAisle.FLOOR_Y, aisle.aisleZ());
        Selection machine = util.select().position(pump).add(util.select().position(pipe))
                .add(util.select().position(basin)).add(util.select().position(mixer));
        Vec3 tank = tankOf(dock);
        Vec3 click = util.vector().blockSurface(dock, Direction.NORTH);
        FluidKey water = FluidKey.of(Fluids.WATER);
        ItemStack tankItem = WareworksItems.CRANE_FLUID_TANK.asStack();

        scene.rotateCameraY(CAMERA_TURN);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(aisleLine, Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(bay).add(util.select().position(station)), Direction.DOWN);
        scene.idle(FADE_IDLE);

        // --- 1. the tank: one click on the dock ---------------------------------------------------------------------
        scene.overlay().showControls(click, Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(tankItem);
        scene.idle(CONTROL_LEAD);
        showTank(scene, dock, tankItem, Optional.empty(), 0);
        scene.overlay().showText(TEXT_TICKS)
                .text("Use a Crane Fluid Tank on the crane dock: the crane then carries the fluid of production "
                        + "patterns in its own tank")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(tank);
        scene.idle(TEXT_IDLE);

        // --- 2. pumping at the bay ----------------------------------------------------------------------------------
        CraneScript crane = CraneScript.parkedAt(scene, dock);
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(BAY_POSITION, 0, LocationKind.STORAGE.armStroke(), Side.RIGHT),
                CranePhase.EXTEND_SOURCE);
        scene.overlay().showText(TEXT_TICKS)
                .text("When a pattern needs a fluid, the crane pumps up to 4000 mB of it from a Fluid Bay into the tank")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(util.vector().topOf(bay));
        crane.show(CranePhase.PICK);
        for (int step = 1; step <= TRANSFER_STEPS; step++) {
            int held = TRIP_MB * step / TRANSFER_STEPS;
            int moved = TRIP_MB / TRANSFER_STEPS;
            showTank(scene, dock, tankItem, Optional.of(water), held);
            scene.world().modifyBlockEntity(bay, FluidBayBlockEntity.class,
                    bayEntity -> bayEntity.drain(moved, false));
            scene.idle(STEP_TICKS);
        }
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(BAY_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_SOURCE);

        // --- 3. pouring at the station ------------------------------------------------------------------------------
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(STATION_POSITION, 0, LocationKind.PRODUCTION.armStroke(), Side.LEFT),
                CranePhase.EXTEND_TARGET);
        scene.overlay().showText(TEXT_TICKS)
                .text("At the production station it pours the fluid into one of two compartments of 2000 mB, one "
                        + "fluid each")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(station));
        crane.show(CranePhase.DROP);
        for (int step = TRANSFER_STEPS - 1; step >= 0; step--) {
            int held = TRIP_MB * step / TRANSFER_STEPS;
            showTank(scene, dock, tankItem, held == 0 ? Optional.empty() : Optional.of(water), held);
            scene.idle(STEP_TICKS);
        }
        scene.idle(Math.max(0, TEXT_IDLE - TRANSFER_STEPS * STEP_TICKS));
        crane.moveTo(CranePose.at(STATION_POSITION, 0, Side.LEFT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);

        // --- 4. the player's machine behind the station -------------------------------------------------------------
        scene.world().showSection(machine, Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.overlay().showOutline(PonderPalette.GREEN, "machine", machine, TEXT_TICKS);
        scene.overlay().showText(TEXT_TICKS)
                .text("Pump it out of the station: a pump on its back and a pipe carry the fluid to the Basin under "
                        + "your Mixer")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(pump, Direction.NORTH));
        scene.idle(TEXT_IDLE);

        scene.overlay().showText(TEXT_TICKS)
                .text("No buckets and no arm: Wareworks only carries the fluid, your Mixer makes the product")
                .attachKeyFrame()
                .colored(PonderPalette.BLUE)
                .placeNearTarget()
                .pointAt(util.vector().topOf(mixer));
        scene.idle(TEXT_IDLE);

        // --- 5. the wrench ------------------------------------------------------------------------------------------
        scene.overlay().showControls(click, Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(CONTROL_LEAD);
        showTank(scene, dock, ItemStack.EMPTY, Optional.empty(), 0);
        scene.overlay().showText(TEXT_TICKS)
                .text("A Wrench on the dock takes the tank out with its fluid, but not while the crane pumps or pours")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(tank);
        scene.idle(TEXT_IDLE);

        scene.markAsFinished();
    }

    /** Shows {@code tankItem} fitted with {@code millibuckets} of {@code fluid}; an empty stack shows no tank. */
    private static void showTank(CreateSceneBuilder scene, BlockPos dock, ItemStack tankItem,
            Optional<FluidKey> fluid, int millibuckets) {
        ItemStack shown = tankItem.copy();
        scene.world().modifyBlockEntity(dock, StackerCraneBlockEntity.class,
                crane -> crane.showClientTank(shown, fluid, millibuckets));
    }

    /**
     * The centre of the tank on a crane parked on {@code dock}: the tank's centre in the north-facing model
     * ({@code CraneModelLayout#TANK_*_PX}) turned about the block centre so that the model's north looks down the aisle,
     * as {@code CraneLightScenes#lampOf} turns the status lamp.
     */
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
