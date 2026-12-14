package dev.wareworks.client.render;

/**
 * Dimensions of the stacker crane partial models that {@link StackerCraneRenderer} relies on, and the pose math that
 * places the parts ({@code docs/stacker-crane.md} §7.1). Pure Java, so the model coherence can be checked by JUnit
 * ({@code CraneModelLayoutTest} reads the model JSON files against these values).
 * <p>
 * Units: {@code *_PX} values are model pixels (16 per block) in the model frame of {@link WareworksPartialModels}
 * (aisle direction north = -Z, right rack side east = +X, y = 0 at the floor of the crane's level); {@code *_BLOCKS}
 * values and the results of the methods are blocks.
 */
public final class CraneModelLayout {
    /** Model pixels per block. */
    public static final float PIXELS_PER_BLOCK = 16.0F;
    /** Centre of a block in model pixels; the pivot of centred parts (wheel, cog). */
    public static final float BLOCK_CENTER_PX = 8.0F;

    // --- base -----------------------------------------------------------------------------------------------------

    /** Top of the warehouse rail head, where the wheels touch (same profile as {@code warehouse_rail}). */
    public static final float RAIL_TOP_PX = 3.0F;
    /**
     * Wheel radius; the wheel model is a disc of this radius around the block centre, plus a copy turned by 45° whose
     * corners reach {@code √2} times as far. Small enough that the wheels stay below {@link #CHASSIS_TOP_PX} and inside the
     * chassis ends at every angle (no face in the chassis top plane, nothing poking through it).
     */
    public static final float WHEEL_RADIUS_PX = 2.0F;
    /** Height of the wheel axles: the wheels stand on the rail head. */
    public static final float WHEEL_AXLE_Y_PX = RAIL_TOP_PX + WHEEL_RADIUS_PX;
    /**
     * Axle position of the front wheel (towards the aisle direction). Moved in from 3.5 px in M21: the chassis had to
     * come back from the block edge so that the machine can swing a quarter turn without sweeping into the rack blocks
     * beside a corner ({@link #TURN_SWEEP_RADIUS_PX}), and a wheel must stay inside the chassis at every angle.
     */
    public static final float FRONT_WHEEL_Z_PX = 4.5F;
    /** Axle position of the rear wheel (towards the dock end); moved in with {@link #FRONT_WHEEL_Z_PX}. */
    public static final float REAR_WHEEL_Z_PX = 11.5F;
    /** Top of the chassis: the mast stands on it and the carriage rests on it at level 0. */
    public static final float CHASSIS_TOP_PX = 8.0F;

    /**
     * Largest distance from the block centre, in model pixels, any part of the machine may reach in the horizontal
     * plane (M21, ADR-033).
     * <p>
     * Since the crane turns corners, the whole tower rotates about the centre of the block it stands on, so every
     * corner of every part sweeps a circle of its own distance from that centre. Half a block is
     * {@value #BLOCK_CENTER_PX} px, and the blocks beside a corner are rack positions holding a player's chests — so
     * anything reaching further than this visibly cuts through them while it swings.
     * <p>
     * {@value #TURN_SWEEP_RADIUS_PX} px leaves an accepted graze of at most 1 px, in the family of the block-item
     * lintel accepted in M4; pulling every part inside {@value #BLOCK_CENTER_PX} px would undo M5's visual-weight pass
     * and leave an 11 px machine. It is not a lazy limit but the closest round one to the geometry: a square body 12 px
     * across — the chassis, and the mast that stands on it — already has its corners 8.49 px from the centre, so
     * <b>only a pole could stay inside half a block</b>, and what is left to choose is how much of a corner may reach
     * out. What it reaches into is a corner of a body, never a face: for the ~3 ticks of a swing, at the one angle
     * where a corner points straight at a neighbour.
     * <p>
     * Below the rail head this budget does not apply at all, because down there the neighbouring block is not air but
     * the solid bed of the next rail; nothing but the wheels reaches that low, and they stay inside the block at every
     * angle. {@code CraneModelLayoutTest#theMachineSweepStaysInsideItsBlockWhileItTurns} and
     * {@code #nothingBelowTheRailHeadLeavesItsOwnBlockWhileItTurns} pin both at every yaw, for every part, the carried
     * items included, so a later model edit cannot widen them silently.
     */
    public static final float TURN_SWEEP_RADIUS_PX = 9.0F;

    /** Scale of Create's shaftless cogwheel (18 px across) used as the drive cog on the chassis front. */
    public static final float DRIVE_COG_SCALE = 0.35F;
    /** Centre of the drive cog; it turns about the aisle axis in front of the chassis. */
    public static final float DRIVE_COG_Y_PX = 6.5F;
    /**
     * Centre of the drive cog along the aisle. Moved in from the block face (0 px) in M21 so that the cog, too, stays
     * within {@link #TURN_SWEEP_RADIUS_PX} while the machine swings a quarter turn; it still stands proud of the
     * chassis front, and its back face is not coplanar with it.
     */
    public static final float DRIVE_COG_Z_PX = 1.0F;
    /**
     * Radius of Create's {@code cogwheel_shaftless} model in its own frame, in model pixels: its teeth reach from
     * {@code -1} to {@code 17}, so 9 px from the block centre (verified against the Create 6.0.10 assets).
     */
    public static final float DRIVE_COG_MODEL_RADIUS_PX = 9.0F;
    /** Half the thickness of that model, in model pixels: the gear plate spans {@code 6..10}. */
    public static final float DRIVE_COG_MODEL_HALF_DEPTH_PX = 2.0F;

    // --- mast -----------------------------------------------------------------------------------------------------

    /** Bottom of the first mast segment (on the chassis). */
    public static final float MAST_BASE_Y_PX = CHASSIS_TOP_PX;
    /** Height of the mast cap model: it ends inside the block its bottom stands in (issue #66). */
    public static final float MAST_TOP_HEIGHT_PX = 7.0F;

    // --- lights (issue #65) ---------------------------------------------------------------------------------------

    /**
     * Centre of the status lamp's lens ({@code status_lamp.json}): on the chassis top at its front east corner, its
     * east face flush with the chassis side, in front of the carriage's lip and beside the drive cog, so it faces the
     * aisle direction and is seen from in front, from above and from the side. Moved to the side for the Crane Fluid
     * Tank (issue #70), which reaches up to it, and one pixel deep, so the tank's hose passes behind it. Its glow is
     * drawn around the lens ({@link #STATUS_LAMP_GLOW_X_PX}).
     */
    public static final float STATUS_LAMP_X_PX = 13.0F;
    public static final float STATUS_LAMP_Y_PX = 8.75F;
    public static final float STATUS_LAMP_Z_PX = 2.0F;
    /**
     * Centre and size of the status lamp's additive glow: the lens plus about half a pixel all round, except on its west
     * side, where the glow stops an eighth of a pixel east of the tank's frame ({@link #TANK_MAX_X_PX}) so it never
     * shines out of the tank (owner, 14.12.). The lens itself touches the frame, so on that side the glow leaves the
     * lens's westmost eighth of a pixel uncovered; its centre is therefore a little east of the lens's.
     */
    public static final float STATUS_LAMP_GLOW_X_PX = 13.375F;
    public static final float STATUS_LAMP_GLOW_WIDTH_PX = 2.5F;
    public static final float STATUS_LAMP_GLOW_HEIGHT_PX = 2.75F;
    public static final float STATUS_LAMP_GLOW_DEPTH_PX = 2.25F;
    /**
     * Highest point of the Crane Beacon in the mast cap's frame: the cap's own height, so that a crane door built for
     * the crane without a beacon still clears it ({@code CraneDoorLayoutTest#theLipClearsTheMastTop}).
     */
    public static final float BEACON_TOP_PX = MAST_TOP_HEIGHT_PX;
    /**
     * The beacon stands in front of the mast cap (the cap's front face is at this z in the north-facing frame): on
     * the cap there is no room, its cheeks and drum fill it up to {@link #MAST_TOP_HEIGHT_PX}.
     */
    public static final float BEACON_MAX_Z_PX = 11.0F;
    /**
     * How much the beam model ({@code beacon_beam.json}, one half of the beam, one block from the dome's centre to its
     * north end) is stretched along its length at most: about three blocks of beam, drawn once on each side of the
     * dome. Since the model's half is one block long, the stretch is the beam's length in blocks; the renderer
     * shortens each side to where the first solid block stops it ({@link BeamReach}, ADR-092).
     */
    public static final float BEACON_BEAM_LENGTH_SCALE = 3.0F;
    /** Height of the beam's middle above the mast cap's bottom, in the cap's frame: where {@link BeamReach} looks. */
    public static final float BEACON_BEAM_Y_PX = 4.5F;

    // --- Crane Fluid Tank (issue #70, ADR-093, design §5.6) -------------------------------------------------------

    /**
     * The tank ({@code tank_shell.json}), reworked after the owner saw the first shots ("A überarbeiten"): one copper
     * tank across the chassis front from the rail head to a quarter pixel under the carriage's lip at level 0, as wide
     * as the status lamp beside it leaves ({@link #STATUS_LAMP_X_PX}), centred on the crane. Its lower part stands in
     * front of the chassis and the buffers, its crown lies on the chassis top back to the carriage deck's front. Its
     * front is a frame round a window into the aisle direction, in which the fluid is drawn
     * ({@link #TANK_FLUID_MIN_X_PX} ..).
     */
    public static final float TANK_MIN_X_PX = 4.0F;
    public static final float TANK_MAX_X_PX = 12.0F;
    public static final float TANK_MIN_Y_PX = 3.25F;
    public static final float TANK_MAX_Y_PX = 9.25F;
    /**
     * Front of the tank: the drive cog's front, so the tank adds nothing to the crane's length (crane doors,
     * {@code CraneDoorLayout#craneHalfLengthPx}).
     */
    public static final float TANK_MIN_Z_PX = 0.3F;
    /** Back of the tank's crown: the carriage deck's front at level 0, so the tank is as deep as it can be (2.7 px). */
    public static final float TANK_MAX_Z_PX = 3.0F;
    /** The window's cavity, where the fluid is drawn: full at {@link #TANK_FLUID_MAX_Y_PX}. */
    public static final float TANK_FLUID_MIN_X_PX = 5.0F;
    public static final float TANK_FLUID_MAX_X_PX = 11.0F;
    public static final float TANK_FLUID_MIN_Y_PX = 4.0F;
    public static final float TANK_FLUID_MAX_Y_PX = 8.5F;
    public static final float TANK_FLUID_MIN_Z_PX = 0.4F;
    public static final float TANK_FLUID_MAX_Z_PX = 0.95F;
    /** Thickness of the tank's hose: every run of it is half a pixel square. */
    public static final float TANK_HOSE_THICKNESS_PX = 0.5F;
    /**
     * Bottom of the hose's mast run: on the base hose's last piece, which lies on the chassis top in the front east
     * corner of the mast's east column (owner, 14.12.: the hose lies against the mast). That corner, in front of the
     * carriage's east guide and east of its front guide, is where the hose passes the carriage.
     */
    public static final float TANK_HOSE_BASE_Y_PX = CHASSIS_TOP_PX + TANK_HOSE_THICKNESS_PX;
    /**
     * Bottom of the carriage's hose riser in the carriage model (authored at level 0): on the base hose's last piece,
     * so at level 0 the riser stands on it and above level 0 the mast run fills the gap between them.
     */
    public static final float TANK_HOSE_CARRIAGE_Y_PX = CHASSIS_TOP_PX + TANK_HOSE_THICKNESS_PX;

    // --- carriage and arm -----------------------------------------------------------------------------------------

    /** Top of the carriage guide frame, where the hoist belt is attached. */
    public static final float CARRIAGE_TOP_Y_PX = 15.0F;
    /** How far the inner stage (and the grabber) moves at full extension: into the rack position one block aside. */
    public static final double ARM_REACH_BLOCKS = 1.0;
    /** Share of the extension the outer stage moves. */
    public static final double OUTER_STAGE_SHARE = 0.5;
    /** Front face of the retracted grabber, on the extension side; at full reach it stops just before the inventory. */
    public static final float GRABBER_FRONT_PX = 15.5F;

    // --- held items -----------------------------------------------------------------------------------------------

    /** Top of the inner stage, where held items lie. */
    public static final float ITEM_REST_Y_PX = 11.5F;
    /** Item model scale (a flat item is then 5.4 px across). */
    public static final float ITEM_SCALE = 0.34F;
    /** Thickness of a flat (generated) item model in its fixed display transform, before {@link #ITEM_SCALE}. */
    public static final float FLAT_ITEM_THICKNESS_PX = 1.0F;
    /** Edge of a block item model in its fixed display transform (half a block), before {@link #ITEM_SCALE}. */
    public static final float BLOCK_ITEM_SIZE_PX = 8.0F;
    /** Item positions along the arm (retracted, extension towards +X): the first held type next to the grabber. */
    public static final float[] ITEM_SLOT_X_PX = {9.5F, 4.0F};
    /** Item position across the arm (its centre line). */
    public static final float ITEM_Z_PX = BLOCK_CENTER_PX;
    /** Held amount from which a second item model is stacked on the first. */
    public static final long SECOND_ITEM_COPY_MIN_COUNT = 32;
    /** Height of one stacked copy of a flat item and of a block item. */
    public static final float FLAT_ITEM_STACK_PX = 0.6F;
    public static final float BLOCK_ITEM_STACK_PX = 2.8F;
    /** Yaw between stacked copies, so a pile does not look like one item. */
    public static final float ITEM_STACK_YAW_DEGREES = 20.0F;

    private CraneModelLayout() {
    }

    /** Blocks the outer stage is moved towards the arm side at {@code arm} extension ({@code 0..1}). */
    public static double outerStageOffset(double arm) {
        return arm * ARM_REACH_BLOCKS * OUTER_STAGE_SHARE;
    }

    /** Blocks the inner stage and the grabber are moved towards the arm side at {@code arm} extension ({@code 0..1}). */
    public static double innerStageOffset(double arm) {
        return arm * ARM_REACH_BLOCKS;
    }

    /**
     * Wheel rotation in radians about the +X axis after travelling {@code travelBlocks} along the aisle: rolling towards the
     * aisle direction (-Z) turns the wheel top forwards.
     */
    public static double wheelAngle(double travelBlocks) {
        return -travelBlocks * PIXELS_PER_BLOCK / WHEEL_RADIUS_PX;
    }

    /**
     * How far a model corner at {@code (xPx, zPx)} is from the block centre — its sweep radius when the machine turns
     * about that centre. Compared against {@link #TURN_SWEEP_RADIUS_PX}.
     */
    public static double sweepRadiusPx(double xPx, double zPx) {
        return Math.hypot(xPx - BLOCK_CENTER_PX, zPx - BLOCK_CENTER_PX);
    }

    /**
     * Sweep radius of the drive cog, which is not one of this mod's models: Create's cogwheel stood up to face the
     * aisle, scaled by {@link #DRIVE_COG_SCALE} about its own centre and moved to {@link #DRIVE_COG_Z_PX}. Its widest
     * corner is half its scaled diameter to the side and half its scaled thickness in front.
     */
    public static double driveCogSweepRadiusPx() {
        double half = DRIVE_COG_MODEL_RADIUS_PX * DRIVE_COG_SCALE;
        double halfDepth = DRIVE_COG_MODEL_HALF_DEPTH_PX * DRIVE_COG_SCALE;
        return sweepRadiusPx(BLOCK_CENTER_PX + half, DRIVE_COG_Z_PX - halfDepth);
    }

    /** Bottom of the mast cap above the crane's floor, in blocks, for a mast of {@code mastHeight} segments. */
    public static double mastTopY(int mastHeight) {
        return MAST_BASE_Y_PX / PIXELS_PER_BLOCK + mastHeight;
    }

    /** Bottom of the hoist belt (top of the carriage) for the carriage at level {@code liftY}, in blocks. */
    public static double hoistBeltBottomY(double liftY) {
        return liftY + CARRIAGE_TOP_Y_PX / PIXELS_PER_BLOCK;
    }

    /** Length of the hoist belt between the carriage and the mast cap, in blocks; never negative. */
    public static double hoistBeltLength(double liftY, int mastHeight) {
        return Math.max(0.0, mastTopY(mastHeight) - hoistBeltBottomY(liftY));
    }

    /**
     * Length of the tank's hose up the mast, from the base hose ({@link #TANK_HOSE_BASE_Y_PX}) to the carriage's riser
     * ({@link #TANK_HOSE_CARRIAGE_Y_PX}) for the carriage at level {@code liftY}, in blocks; never negative. Like
     * {@link #hoistBeltLength}, the renderer draws it in pieces of one block, the last one scaled to what is left.
     */
    public static double tankHoseLength(double liftY) {
        return Math.max(0.0, liftY + (TANK_HOSE_CARRIAGE_Y_PX - TANK_HOSE_BASE_Y_PX) / PIXELS_PER_BLOCK);
    }

    /**
     * Whether the drive cog is drawn: not on a tank crane. Its one place on the chassis front is inside the tank, and
     * behind the tank is the chassis, so a fitted tank hides it (issue #70 rework, owner: the cog goes behind the tank).
     */
    public static boolean drawsDriveCog(boolean tank) {
        return !tank;
    }

    /** Height of the fluid drawn in the tank's window for {@code millibuckets} of {@code capacity}, in model pixels. */
    public static float tankFluidTopPx(int millibuckets, int capacity) {
        double share = capacity <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, millibuckets / (double) capacity));
        return (float) (TANK_FLUID_MIN_Y_PX + share * (TANK_FLUID_MAX_Y_PX - TANK_FLUID_MIN_Y_PX));
    }

    /** Overlap below which a part is not counted as reaching into a block, in blocks. */
    public static final double CELL_EPSILON = 1.0E-4;

    /**
     * The lowest block (counted from the crane's floor) a part from {@code bottom} to {@code top} blocks reaches into.
     * A part standing exactly on a block boundary starts in the block above it.
     */
    public static int firstCell(double bottom) {
        return (int) Math.floor(bottom + CELL_EPSILON);
    }

    /**
     * The highest block (counted from the crane's floor) a part from {@code bottom} to {@code top} blocks reaches into.
     * A part ending exactly on a block boundary does not reach into the block above: the mast cap of a crane in a crane
     * door as high as its mast ends inside the door's top block, not in the wall above it (issue #66).
     */
    public static int lastCell(double bottom, double top) {
        return Math.max(firstCell(bottom), (int) Math.floor(top - CELL_EPSILON));
    }
}
