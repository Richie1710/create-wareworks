package dev.wareworks.client.ponder.scenes;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.registry.WareworksBlocks;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.EntityElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Ponder scene of the crane door (issue #64, ADR-090): a rail line through a wall, the sill swapped in for the rail
 * with one click, door parts stacked to the top of the mast, the crane driving through while the curtains roll up, a
 * pig that stays in front of the closed door and the player's own door beside it.
 * <p>
 * Stage: the 9 x 7 x 5 template, the aisle along +X at {@code z = 2} (controller {@code x = 0}, dock {@code x = 1},
 * rails {@code x = 2..8}), the wall across it at {@code x = 5} (aisle position 4) up to {@code y = 4}. The plate is
 * nine long and five deep, so the base plate is configured as a square of nine shifted two blocks north, which keeps
 * the stage in the middle of the view.
 * <p>
 * The door opens by itself: its block entity reads the scene's crane like any loaded dock (ADR-090), so the scene only
 * drives the crane. The {@code ponder} visual scenario checks at 60 % of the scene that the door's lead really drew a
 * fully open frame, so the crane must stand in the door cell then: the dwell there is made long enough for that, from
 * the scene's own tick count ({@link Clock}). The storyboard also runs during lang datagen without a level, so nothing
 * here reads the level outside instruction callbacks.
 */
public final class CraneDoorScenes {
    private static final int TEXT_TICKS = 70;
    private static final int TEXT_IDLE = 80;
    private static final int FADE_IDLE = 15;
    private static final int CONTROL_TICKS = 40;
    private static final int CONTROL_LEAD = 10;
    /** The scenario's middle moment, in percent of the scene, and the ticks it must lie inside the dwell by. */
    private static final int MIDDLE_PERCENT = 60;
    private static final int MIDDLE_MARGIN = 30;
    private static final int MAX_DWELL = 2000;
    /** Degrees the view turns for the dwell in the door cell, so the crane shows in the open door. */
    private static final float DWELL_CAMERA_TURN = -45.0F;
    /** Ticks the pig takes to walk up to the door. */
    private static final int PIG_WALK_TICKS = 40;
    private static final int AISLE_Z = 2;
    private static final int DOOR_X = 5;
    private static final int WALL_TOP_Y = 4;
    /** Aisle position of the door cell and of the last rail. */
    private static final int DOOR_POSITION = 4;
    private static final int LAST_POSITION = 7;
    private static final float FACING_EAST = -90.0F;
    /** Half a pig's width: where it stands when its nose touches the door's west face. */
    private static final double PIG_HALF_WIDTH = 0.47;
    /** Height of a rail's top surface above its block's bottom, where the pig walks. */
    private static final double RAIL_TOP = 3.0 / 16.0;

    private CraneDoorScenes() {
    }

    /** Counts the scene's blocking ticks, so a later moment can be placed exactly. */
    private static final class Clock {
        private final CreateSceneBuilder scene;
        private int ticks;

        Clock(CreateSceneBuilder scene) {
            this.scene = scene;
        }

        void idle(int amount) {
            scene.idle(amount);
            ticks += amount;
        }

        void moved(int amount) {
            ticks += amount;
        }
    }

    /** The crane door, from the wall to the crane passing through it. */
    public static void overview(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("crane_door", "Driving Stacker Cranes through a Crane Door");
        scene.configureBasePlate(0, -2, 9);
        scene.scaleSceneView(0.9f);
        Clock clock = new Clock(scene);

        PonderAisle stage = new PonderAisle(AISLE_Z, 1, 8, 9);
        BlockPos dock = stage.dock(util);
        BlockPos controller = stage.controller(util);
        BlockPos sill = util.grid().at(DOOR_X, PonderAisle.FLOOR_Y, AISLE_Z);
        BlockPos lowerPart = sill.above();
        BlockPos upperPart = sill.above(2);
        // The wall's near end in Ponder's view is its north end, so the player's own door goes there.
        BlockPos playerDoor = util.grid().at(DOOR_X, PonderAisle.FLOOR_Y, AISLE_Z - 2);

        stage.placeAisle(scene, util);
        Selection wall = util.select().fromTo(DOOR_X, PonderAisle.FLOOR_Y, 0, DOOR_X, WALL_TOP_Y, AISLE_Z - 1)
                .add(util.select().fromTo(DOOR_X, PonderAisle.FLOOR_Y, AISLE_Z + 1, DOOR_X, WALL_TOP_Y, AISLE_Z + 2))
                .add(util.select().position(DOOR_X, WALL_TOP_Y, AISLE_Z));
        scene.world().setBlocks(wall, Blocks.STONE_BRICKS.defaultBlockState(), false);
        BlockState part = WareworksBlocks.CRANE_DOOR.getDefaultState().setValue(CraneDoorBlock.AXIS, Direction.Axis.X);
        scene.world().setBlock(lowerPart, part, false);
        scene.world().setBlock(upperPart, part, false);
        scene.world().setKineticSpeed(util.select().everywhere(), 0);

        scene.showBasePlate();
        clock.idle(10);
        scene.world().showSection(util.select().position(controller).add(util.select().position(dock)),
                Direction.DOWN);
        scene.world().showSection(stage.rails(util), Direction.DOWN);
        clock.idle(FADE_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("A Crane Door lets Stacker Cranes drive through a wall between two rooms")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(sill));
        clock.idle(TEXT_IDLE);

        // --- the wall ------------------------------------------------------------------------------------------------
        scene.world().showSection(wall, Direction.DOWN);
        clock.idle(FADE_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Build the wall of full blocks across the aisle, leaving the rail and the space above it open")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(util.grid().at(DOOR_X, 2, AISLE_Z - 1), Direction.WEST));
        clock.idle(TEXT_IDLE);

        // --- the sill: one click on the rail -----------------------------------------------------------------------
        scene.overlay().showControls(util.vector().topOf(sill), Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(WareworksBlocks.CRANE_DOOR_SILL.asStack());
        clock.idle(CONTROL_LEAD);
        scene.world().setBlock(sill, WareworksBlocks.CRANE_DOOR_SILL.getDefaultState()
                .setValue(WarehouseRailBlock.AXIS, Direction.Axis.X), true);
        scene.overlay().showText(TEXT_TICKS)
                .text("Use a Crane Door Sill on the rail: it replaces the rail in one step, in a straight run only")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().topOf(sill));
        clock.idle(TEXT_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Sneak while using it to place a sill beside the rail instead")
                .placeNearTarget()
                .pointAt(util.vector().topOf(sill));
        clock.idle(TEXT_IDLE);

        // --- the door parts, stacked to the top of the mast --------------------------------------------------------
        scene.overlay().showControls(util.vector().topOf(sill), Pointing.DOWN, CONTROL_TICKS)
                .rightClick()
                .withItem(WareworksBlocks.CRANE_DOOR.asStack());
        clock.idle(CONTROL_LEAD);
        scene.world().showSection(util.select().position(lowerPart), Direction.DOWN);
        clock.idle(FADE_IDLE);
        scene.world().showSection(util.select().position(upperPart), Direction.DOWN);
        clock.idle(FADE_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("Stack Crane Doors on the sill until they reach the top of the crane's mast")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(upperPart, Direction.WEST));
        clock.idle(TEXT_IDLE);

        // --- the crane drives through --------------------------------------------------------------------------------
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);
        scene.effects().rotationSpeedIndicator(dock);
        CraneScript crane = CraneScript.parkedAt(scene, dock);
        CranePose inTheDoor = CranePose.at(DOOR_POSITION, 0, Side.LEFT);
        CranePose atTheEnd = CranePose.at(LAST_POSITION, 0, Side.LEFT);
        clock.moved(crane.moveTo(inTheDoor, CranePhase.TRAVEL_TO_TARGET));

        // What follows the dwell, worked out before it, so the scene's middle moment falls inside it.
        int after = CraneScript.moveTicks(inTheDoor, atTheEnd, CraneScript.PONDER_RPM)
                + FADE_IDLE + PIG_WALK_TICKS + TEXT_IDLE + CONTROL_LEAD + TEXT_IDLE + 10;
        int dwell = dwellTicks(clock.ticks, after);
        // Turned to look along the aisle while the crane stands in the door: from the default angle the wall hides it.
        scene.rotateCameraY(DWELL_CAMERA_TURN);
        scene.overlay().showText(Math.min(dwell, TEXT_TICKS + 30))
                .text("When a crane comes, the door rolls up for it and closes again behind it")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(upperPart, Direction.WEST));
        clock.idle(dwell);
        scene.rotateCameraY(-DWELL_CAMERA_TURN);
        clock.moved(crane.moveTo(atTheEnd, CranePhase.IDLE));

        // --- nothing else passes: a pig on the near side walks up to the closed door and stops ----------------------
        double pigY = sill.getY() + RAIL_TOP;
        double pigZ = AISLE_Z + 0.5;
        double pigStartX = DOOR_X - 2.2;
        double pigStopX = DOOR_X - PIG_HALF_WIDTH;
        ElementLink<EntityElement> pig = scene.world().createEntity(level -> {
            Pig animal = EntityType.PIG.create(level);
            if (animal == null)
                throw new IllegalStateException("no pig for the crane door scene");
            animal.moveTo(pigStartX, pigY, pigZ, FACING_EAST, 0.0F);
            animal.setYBodyRot(FACING_EAST);
            animal.setYHeadRot(FACING_EAST);
            return animal;
        });
        clock.idle(FADE_IDLE);
        for (int tick = 1; tick <= PIG_WALK_TICKS; tick++) {
            double x = pigStartX + (pigStopX - pigStartX) * tick / PIG_WALK_TICKS;
            scene.world().modifyEntity(pig, entity -> {
                entity.setOldPosAndRot();
                entity.setPos(x, entity.getY(), entity.getZ());
            });
            clock.idle(1);
        }
        scene.overlay().showText(TEXT_TICKS)
                .text("For the game it is always a closed full block: mobs and items stay behind")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(lowerPart, Direction.WEST));
        clock.idle(TEXT_IDLE);

        // --- the player's own door -----------------------------------------------------------------------------------
        BlockState door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        scene.world().setBlock(playerDoor, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), true);
        scene.world().setBlock(playerDoor.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), false);
        clock.idle(CONTROL_LEAD);
        scene.overlay().showText(TEXT_TICKS)
                .text("Players need a door of their own beside it")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(util.vector().blockSurface(playerDoor.above(), Direction.WEST));
        clock.idle(TEXT_IDLE);
        clock.idle(10);

        scene.markAsFinished();
    }

    /**
     * The dwell in the door cell that puts {@value #MIDDLE_PERCENT} % of the scene at least
     * {@value #MIDDLE_MARGIN} ticks inside it, given the ticks {@code before} it and {@code after} it, and never
     * shorter than a caption.
     */
    static int dwellTicks(int before, int after) {
        for (int dwell = TEXT_IDLE + 20; dwell <= MAX_DWELL; dwell += 5) {
            int middle = (before + dwell + after) * MIDDLE_PERCENT / 100;
            if (middle >= before + MIDDLE_MARGIN && middle <= before + dwell - MIDDLE_MARGIN)
                return dwell;
        }
        throw new IllegalStateException("no dwell up to " + MAX_DWELL + " ticks puts the crane door scene's middle "
                + "moment into the door cell (" + before + " ticks before, " + after + " after)");
    }
}
