package dev.wareworks.client.render;

/**
 * Dimensions of the crane door's curtain partials that {@link CraneDoorRenderer} relies on (issue #64, design §5.2,
 * §5.3). Pure Java, so {@code CraneDoorLayoutTest} can check the model files against them.
 * <p>
 * Units are model pixels (16 per block). The curtain models are authored crossing the Z axis, on the north face of the
 * cell ({@code z} from {@link #CURTAIN_INSET_PX} to {@code CURTAIN_INSET_PX + CURTAIN_DEPTH_PX}); the renderer turns a
 * copy half around for the opposite face and a quarter turn for a door whose travel axis is X.
 */
public final class CraneDoorLayout {
    /** Depth of a curtain: together with the inset at most one pixel ("höchstens 1 Pixel dick"). */
    public static final float CURTAIN_DEPTH_PX = 0.9F;
    /** The curtain's outer face lies this far inside the cell face, so it never z-fights the rail bed's end face. */
    public static final float CURTAIN_INSET_PX = 0.1F;
    /** What is left of an open door at its top edge: at most one pixel, or the mast would run into it. */
    public static final float OPEN_LIP_PX = 1.0F;
    /** Height of one slat; a curtain block is {@code 16 / SLAT_HEIGHT_PX} slats. */
    public static final float SLAT_HEIGHT_PX = 2.0F;
    /** Front end of the crane along its travel direction: the buffers on the chassis front (base model). */
    public static final float CRANE_FRONT_Z_PX = 1.0F;
    /** Rear end of the crane along its travel direction: the back of the mast (mast segment and cap models). */
    public static final float CRANE_REAR_Z_PX = 15.0F;

    private CraneDoorLayout() {
    }

    /**
     * How far the crane reaches from its cell centre along its travel direction, in model pixels: the buffers at the
     * front, the drive cog standing proud of them ({@code CraneModelLayout.DRIVE_COG_*}) and the mast at the back.
     */
    public static double craneHalfLengthPx() {
        double cogFront = CraneModelLayout.DRIVE_COG_Z_PX
                - CraneModelLayout.DRIVE_COG_MODEL_HALF_DEPTH_PX * CraneModelLayout.DRIVE_COG_SCALE;
        double front = CraneModelLayout.BLOCK_CENTER_PX - Math.min(CRANE_FRONT_Z_PX, cogFront);
        double rear = CRANE_REAR_Z_PX - CraneModelLayout.BLOCK_CENTER_PX;
        return Math.max(front, rear);
    }
}
