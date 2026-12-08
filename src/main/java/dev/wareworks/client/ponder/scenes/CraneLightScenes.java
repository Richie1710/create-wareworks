package dev.wareworks.client.ponder.scenes;

import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import dev.wareworks.client.render.CraneModelLayout;
import dev.wareworks.content.crane.CranePauseReason;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.registry.WareworksItems;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.phys.Vec3;

/**
 * Ponder scene of the crane lights (issue #65): the status lamp on the chassis in its four states and the Crane Beacon
 * fitted to the mast head, turning while the crane works, dark without rotation, red on a fault, taken out with a
 * wrench and fitted again dyed.
 * <p>
 * Stage: the small aisle ({@link PonderAisle#SMALL}, 7 x 6 x 7) with a storage location on each side, so the crane
 * carries something real while the beacon turns. The lamps follow {@code StackerCraneBlockEntity#lampState()}: a shown
 * pose that moves or names a phase other than {@code IDLE} is yellow, a parked one green. Without rotation and on an
 * overstressed network the scene names the pause with {@code StackerCraneBlockEntity#showClientPause}, because a Ponder
 * level runs no crane execution that would pause the crane itself; that pause is set after each kinetic speed change,
 * since {@code setKineticSpeed} round-trips the block entity's NBT.
 * <p>
 * The storyboard also runs during lang datagen without a level, so nothing here reads the level outside instruction
 * callbacks.
 */
public final class CraneLightScenes {
    private static final int TEXT_TICKS = 70;
    private static final int TEXT_IDLE = 80;
    private static final int FADE_IDLE = 15;
    private static final int CONTROL_TICKS = 40;
    private static final int CONTROL_LEAD = 10;
    private static final int TRANSFER_TICKS = 15;
    /** Long enough for several blinks of the red lamp (10 ticks on, 10 off). */
    private static final int FAULT_IDLE = 100;
    /** Aisle positions of the storage location the crane takes from (LEFT) and the one it stores into (RIGHT). */
    private static final int SOURCE_POSITION = 3;
    private static final int TARGET_POSITION = 4;
    /** The dyed beacon of the closing beat: blue, so it reads apart from the undyed yellow. */
    private static final int DYED_BLUE = 0x3C64FF;
    /** Degrees the view turns at the start, so it looks at the crane from the far end of its aisle. */
    private static final float CAMERA_TURN = 90.0F;

    private CraneLightScenes() {
    }

    /** The status lamp and the Crane Beacon, from a parked crane to a dyed beacon. */
    public static void lights(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("crane_beacon", "Crane Lights and the Crane Beacon");
        PonderAisle aisle = PonderAisle.SMALL;
        scene.configureBasePlate(0, 0, aisle.plateSize());
        scene.scaleSceneView(0.9f);

        BlockPos dock = aisle.dock(util);
        BlockPos controller = aisle.controller(util);
        aisle.placeAisle(scene, util);
        aisle.placeStorage(scene, util, SOURCE_POSITION, 0, Side.LEFT);
        aisle.placeStorage(scene, util, TARGET_POSITION, 0, Side.RIGHT);
        // setKineticSpeed round-trips block entity NBT, which would overwrite a scripted pose.
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);

        Vec3 lamp = lampOf(dock);
        Vec3 beacon = beaconOf(dock);
        // Clicks on the dock are shown below it, so the box never hides the beacon on the mast head.
        Vec3 click = util.vector().blockSurface(dock, Direction.SOUTH);

        // Turned to look at the crane from the end of its aisle: from the default angle the controller hides the
        // chassis, and the status lamp is on the side the crane drives towards.
        scene.rotateCameraY(CAMERA_TURN);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(util.select().position(controller).add(util.select().position(dock)),
                Direction.DOWN);
        scene.world().showSection(aisle.rails(util), Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(util.select().position(aisle.rack(util, SOURCE_POSITION, 0, Side.LEFT))
                .add(util.select().position(aisle.inventory(util, SOURCE_POSITION, 0, Side.LEFT)))
                .add(util.select().position(aisle.rack(util, TARGET_POSITION, 0, Side.RIGHT)))
                .add(util.select().position(aisle.inventory(util, TARGET_POSITION, 0, Side.RIGHT))), Direction.DOWN);
        scene.idle(FADE_IDLE);
        scene.overlay().showText(TEXT_TICKS)
                .text("The lamp on a Stacker Crane's chassis shows its state: green means ready for work")
                .attachKeyFrame()
                .colored(PonderPalette.GREEN)
                .placeNearTarget()
                .pointAt(lamp);
        scene.idle(TEXT_IDLE);

        // --- the beacon: one click on the dock ---------------------------------------------------------------------
        ItemStack undyed = WareworksItems.CRANE_BEACON.asStack();
        scene.overlay().showControls(click, Pointing.UP, CONTROL_TICKS)
                .rightClick()
                .withItem(undyed);
        scene.idle(CONTROL_LEAD);
        fit(scene, dock, undyed);
        scene.overlay().showText(TEXT_TICKS)
                .text("Use a Crane Beacon on the crane dock to fit it to the top of the mast")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(beacon);
        scene.idle(TEXT_IDLE);

        // --- working: yellow, the beacon turns -----------------------------------------------------------------------
        CraneScript crane = CraneScript.parkedAt(scene, dock);
        scene.overlay().showText(TEXT_TICKS)
                .text("While the crane works, the lamp is yellow and the beacon turns")
                .attachKeyFrame()
                .colored(PonderPalette.OUTPUT)
                .placeNearTarget()
                .pointAt(beacon);
        crane.moveTo(CranePose.at(SOURCE_POSITION, 0, Side.LEFT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(new CranePose(SOURCE_POSITION, 0, CranePose.EXTENDED, Side.LEFT), CranePhase.EXTEND_SOURCE);
        crane.hold(Items.IRON_INGOT, 16);
        crane.dwell(CranePhase.PICK, TRANSFER_TICKS);
        crane.moveTo(CranePose.at(SOURCE_POSITION, 0, Side.LEFT), CranePhase.RETRACT_SOURCE);
        crane.moveTo(CranePose.at(TARGET_POSITION, 0, Side.RIGHT), CranePhase.TRAVEL_TO_TARGET);
        crane.moveTo(new CranePose(TARGET_POSITION, 0, CranePose.EXTENDED, Side.RIGHT), CranePhase.EXTEND_TARGET);
        crane.release();
        crane.dwell(CranePhase.DROP, TRANSFER_TICKS);
        crane.moveTo(CranePose.at(TARGET_POSITION, 0, Side.RIGHT), CranePhase.RETRACT_TARGET);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);
        crane.dwell(CranePhase.IDLE, 20);

        // --- no rotation: dark ---------------------------------------------------------------------------------------
        scene.world().setKineticSpeed(util.select().everywhere(), 0);
        pause(scene, dock, CranePauseReason.NO_ROTATION);
        scene.overlay().showText(TEXT_TICKS)
                .text("Without rotation the crane has no power: the lamp and the beacon go dark")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(lamp);
        scene.idle(TEXT_IDLE);

        // --- a fault: red ------------------------------------------------------------------------------------------
        scene.world().setKineticSpeed(util.select().everywhere(), CraneScript.PONDER_RPM);
        pause(scene, dock, CranePauseReason.OVERSTRESSED);
        scene.overlay().showText(FAULT_IDLE - 10)
                .text("On a fault, such as an overstressed network or a crane that cannot go on, the lamp blinks red "
                        + "and the beacon shines red")
                .attachKeyFrame()
                .colored(PonderPalette.RED)
                .placeNearTarget()
                .pointAt(beacon);
        scene.idle(FAULT_IDLE);
        pause(scene, dock, CranePauseReason.NONE);
        scene.idle(20);

        // --- the wrench takes it out -------------------------------------------------------------------------------
        scene.overlay().showControls(click, Pointing.UP, CONTROL_TICKS)
                .rightClick()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(CONTROL_LEAD);
        fit(scene, dock, ItemStack.EMPTY);
        scene.overlay().showText(TEXT_TICKS)
                .text("A Wrench on the dock takes the beacon out again, with its colour")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(beacon);
        scene.idle(TEXT_IDLE);

        // --- dyed: a colour of its own -----------------------------------------------------------------------------
        ItemStack dyed = WareworksItems.CRANE_BEACON.asStack();
        dyed.set(DataComponents.DYED_COLOR, new DyedItemColor(DYED_BLUE, true));
        scene.overlay().showControls(click, Pointing.UP, CONTROL_TICKS)
                .rightClick()
                .withItem(dyed);
        scene.idle(CONTROL_LEAD);
        fit(scene, dock, dyed);
        scene.overlay().showText(TEXT_TICKS)
                .text("Dyed like leather armour, a beacon shines in the colour of its dyes")
                .attachKeyFrame()
                .placeNearTarget()
                .pointAt(beacon);
        crane.moveTo(CranePose.at(2, 0, Side.LEFT), CranePhase.TRAVEL_TO_SOURCE);
        crane.moveTo(StackerCraneBlockEntity.HOME_POSE, CranePhase.IDLE);
        crane.dwell(CranePhase.IDLE, 30);

        scene.markAsFinished();
    }

    /** Fits {@code stack} to the dock (an empty stack takes the beacon out), as the dock's own click does. */
    private static void fit(CreateSceneBuilder scene, BlockPos dock, ItemStack stack) {
        ItemStack shown = stack.copy();
        scene.world().modifyBlockEntity(dock, StackerCraneBlockEntity.class, crane -> crane.setBeacon(shown));
    }

    private static void pause(CreateSceneBuilder scene, BlockPos dock, CranePauseReason reason) {
        scene.world().modifyBlockEntity(dock, StackerCraneBlockEntity.class, crane -> crane.showClientPause(reason));
    }

    /**
     * The lens of the status lamp of a crane parked on {@code dock}: the lens centre of the north-facing model
     * ({@code CraneModelLayout#STATUS_LAMP_*_PX}) turned about the block centre so that the model's north looks down
     * the aisle ({@link PonderAisle#AISLE}), as the renderer turns the machine.
     */
    private static Vec3 lampOf(BlockPos dock) {
        double pixel = 1.0 / CraneModelLayout.PIXELS_PER_BLOCK;
        double dx = CraneModelLayout.STATUS_LAMP_X_PX * pixel - 0.5;
        double dz = CraneModelLayout.STATUS_LAMP_Z_PX * pixel - 0.5;
        // Clockwise quarter turns from north to the aisle direction: (dx, dz) -> (-dz, dx) each.
        int quarters = Math.floorMod(PonderAisle.AISLE.get2DDataValue() - Direction.NORTH.get2DDataValue(), 4);
        for (int turn = 0; turn < quarters; turn++) {
            double x = -dz;
            dz = dx;
            dx = x;
        }
        return new Vec3(dock.getX() + 0.5 + dx, dock.getY() + CraneModelLayout.STATUS_LAMP_Y_PX * pixel,
                dock.getZ() + 0.5 + dz);
    }

    /** The beacon on the mast head of a crane parked on {@code dock}, at the scenes' mast height. */
    private static Vec3 beaconOf(BlockPos dock) {
        double top = CraneModelLayout.mastTopY(PonderAisle.SCENE_MAST_HEIGHT)
                + CraneModelLayout.MAST_TOP_HEIGHT_PX / 2.0 / CraneModelLayout.PIXELS_PER_BLOCK;
        return new Vec3(dock.getX() + 0.5, dock.getY() + top, dock.getZ() + 0.5);
    }
}
