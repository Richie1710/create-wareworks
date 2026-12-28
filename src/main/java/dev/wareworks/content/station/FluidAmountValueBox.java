package dev.wareworks.content.station;

import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;

import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Where the boxes of a fluid output sit (issue #77, ADR-094): on the top, the back and both sides, never the bottom and
 * never the aisle face, which the crane's arm enters and which a player in a rack wall cannot reach (the deviation from
 * spec §3.2's "Filterslot auf der Front", recorded in ADR-094). A pipe on one face covers that face's boxes; the other
 * faces still work.
 * <p>
 * Two boxes share every such face, one above the other, and their hit spheres never overlap, so which box a click opens
 * never depends on the order Create walks the behaviours in ({@code ValueSettingsInputHandler} takes the first one whose
 * {@code testHit} hits): the <b>amount</b> box ({@link #amount()}) at {@value #AMOUNT_Y_PIXELS} px up with scale
 * {@value #AMOUNT_SCALE} (a 3.2 px sphere, 8.8 to 15.2 px), after {@link PortRankValueBox}, and the <b>filter</b> slot
 * ({@link #filter()}) at {@value #FILTER_Y_PIXELS} px with Create's default scale of 0.5 (a 4 px sphere, 1.5 to
 * 9.5 px). Both are visible without a wrench.
 */
public final class FluidAmountValueBox extends ValueBoxTransform.Sided {
    /** Height of the amount box centre, in pixels. */
    public static final float AMOUNT_Y_PIXELS = 12.0F;
    /** Amount box scale: Create hit-tests within half of it. */
    public static final float AMOUNT_SCALE = 0.4F;
    /** Height of the filter slot centre, in pixels. */
    public static final float FILTER_Y_PIXELS = 5.5F;
    /** Filter slot scale: Create's default for a filter slot. */
    public static final float FILTER_SCALE = 0.5F;
    private static final float CENTER_X_PIXELS = 8.0F;
    private static final float FACE_INSET_PIXELS = 0.5F;
    private static final float BLOCK_PIXELS = 16.0F;

    private final float centerY;
    private final float boxScale;

    private FluidAmountValueBox(float centerY, float boxScale) {
        this.centerY = centerY;
        this.boxScale = boxScale;
        // ValueBoxTransform reads getScale() into its field in its own constructor, before these were set.
        this.scale = boxScale;
    }

    /** The amount box. */
    public static FluidAmountValueBox amount() {
        return new FluidAmountValueBox(AMOUNT_Y_PIXELS, AMOUNT_SCALE);
    }

    /** The filter slot. */
    public static FluidAmountValueBox filter() {
        return new FluidAmountValueBox(FILTER_Y_PIXELS, FILTER_SCALE);
    }

    @Override
    protected Vec3 getSouthLocation() {
        return VecHelper.voxelSpace(CENTER_X_PIXELS, centerY, BLOCK_PIXELS - FACE_INSET_PIXELS);
    }

    @Override
    public float getScale() {
        return boxScale == 0 ? FILTER_SCALE : boxScale;
    }

    /** Top, back and both sides: not the bottom, and not the aisle side the crane reaches through. */
    @Override
    protected boolean isSideActive(BlockState state, Direction direction) {
        return isPlayerFace(state, direction);
    }

    /**
     * Whether {@code direction} is a face the boxes sit on: not the bottom, not the aisle side. Public for the label
     * renderer and the visual harness, which must agree with Create on the faces.
     */
    public static boolean isPlayerFace(BlockState state, Direction direction) {
        return direction != Direction.DOWN
                && direction != state.getOptionalValue(WarehouseStationBlock.FACING).orElse(null);
    }
}
