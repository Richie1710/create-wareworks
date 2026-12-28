package dev.wareworks.client.render;

import dev.wareworks.content.station.FluidAmountValueBox;

/**
 * Where and how large a fluid output draws its filter fluid's name (the follow-up to issue #77, ADR-094 amendment):
 * pure arithmetic, no Minecraft types, so {@code FluidOutputLabelLayoutTest} can hold it to the two value boxes.
 * <p>
 * All lengths are <b>block pixels</b> in the frame of a player face as {@link FluidAmountValueBox} lays it out: x across
 * the face (centre 8), y up the face as the amount number reads (0 at the lower edge). The two boxes leave no readable
 * room <i>between</i> them: Create draws the bucket of the filter slot ({@link #bucketBottomPx()} to
 * {@link #bucketTopPx()}, about 3.4 to 7.6 px) right under the number's box ({@link #amountBottomPx()}, 8.8 px), a gap
 * of about 1.2 px. So the name sits in the next free band under the number, under the bucket: from
 * {@value #LABEL_BOTTOM_PX} to {@value #LABEL_TOP_PX} px, centred, at most {@value #MAX_WIDTH_PX} px wide.
 * <p>
 * Text sizes are in <b>font units</b>: the label is drawn in the filter slot's box frame with Create's font scale, where
 * {@value #UNITS_PER_PIXEL} units make one block pixel. A glyph line is {@value #GLYPH_HEIGHT_UNITS} units tall and the
 * 8x outline adds one unit on every side ({@value #OUTLINE_UNITS}). A name is drawn at {@link #scale(int)}: as large as
 * the band allows, smaller for a long name, and never below {@value #MIN_SCALE}; a name that does not fit even then is
 * cut to {@link #maxTextUnits()} and ends in an ellipsis.
 */
public final class FluidOutputLabelLayout {
    /** Font units per block pixel in the filter slot's box frame: 1 / (font scale 1/64 x box scale 0.5) / 16. */
    public static final float UNITS_PER_PIXEL = 8.0F;
    /** Height of one glyph line in font units (cap height 7 plus the descender row). */
    public static final float GLYPH_HEIGHT_UNITS = 8.0F;
    /** The 8x outline reaches one font unit beyond the glyphs on every side. */
    public static final float OUTLINE_UNITS = 1.0F;
    /** Lower edge of the label band, clear of the face's edge. */
    public static final float LABEL_BOTTOM_PX = 0.5F;
    /** Upper edge of the label band, clear of the bucket's sprite. */
    public static final float LABEL_TOP_PX = 3.2F;
    /** Widest a label may be: the 16 px face less one pixel on each side. */
    public static final float MAX_WIDTH_PX = 14.0F;
    /** Smallest scale a name is drawn at before it is cut: glyphs about 1.25 px tall. */
    public static final float MIN_SCALE = 1.25F;
    /** Width of a block face in pixels. */
    public static final float FACE_PX = 16.0F;
    /** How far in front of the filter box the label floats: the box sits 0.5 px inside the face. */
    public static final float DEPTH_PX = 0.75F;
    /** The face centre across. */
    public static final float CENTER_X_PX = 8.0F;
    /** Create's scale of a flat (non-3D) item in a value box: {@code ValueBoxRenderer#renderItemIntoValueBox}. */
    private static final float FLAT_ITEM_SCALE = 0.5F + 1.0F / 64.0F;

    private FluidOutputLabelLayout() {
    }

    /** Centre height of the label band. */
    public static float centerYPx() {
        return (LABEL_BOTTOM_PX + LABEL_TOP_PX) / 2.0F;
    }

    /** The largest scale: the outlined glyph line fills the band's height. */
    public static float maxScale() {
        return (LABEL_TOP_PX - LABEL_BOTTOM_PX) * UNITS_PER_PIXEL / (GLYPH_HEIGHT_UNITS + 2 * OUTLINE_UNITS);
    }

    /**
     * The scale a name {@code textUnits} font units wide is drawn at: {@link #maxScale()} when it fits, smaller for a
     * longer name so the outlined label is {@link #MAX_WIDTH_PX} wide, never below {@link #MIN_SCALE}.
     */
    public static float scale(int textUnits) {
        float fitting = MAX_WIDTH_PX * UNITS_PER_PIXEL / (Math.max(0, textUnits) + 2 * OUTLINE_UNITS);
        return Math.max(MIN_SCALE, Math.min(maxScale(), fitting));
    }

    /** Whether a name {@code textUnits} wide has to be cut: it is too wide even at {@link #MIN_SCALE}. */
    public static boolean needsCut(int textUnits) {
        return textUnits > maxTextUnits();
    }

    /** The widest text, in font units, that fits {@link #MAX_WIDTH_PX} at {@link #MIN_SCALE} with its outline. */
    public static int maxTextUnits() {
        return (int) Math.floor(MAX_WIDTH_PX * UNITS_PER_PIXEL / MIN_SCALE - 2 * OUTLINE_UNITS);
    }

    /** Width in pixels of the outlined label of a text {@code textUnits} wide drawn at {@code scale}. */
    public static float widthPx(int textUnits, float scale) {
        return (textUnits + 2 * OUTLINE_UNITS) * scale / UNITS_PER_PIXEL;
    }

    /** Height in pixels of the outlined label drawn at {@code scale}. */
    public static float heightPx(float scale) {
        return (GLYPH_HEIGHT_UNITS + 2 * OUTLINE_UNITS) * scale / UNITS_PER_PIXEL;
    }

    /** Lowest the bucket Create draws in the filter slot can reach: half its full sprite below the slot centre. */
    public static float bucketBottomPx() {
        return FluidAmountValueBox.FILTER_Y_PIXELS - bucketHalfPx();
    }

    /** Highest the bucket in the filter slot can reach. */
    public static float bucketTopPx() {
        return FluidAmountValueBox.FILTER_Y_PIXELS + bucketHalfPx();
    }

    /** Lower edge of the amount box, where Create draws the number. */
    public static float amountBottomPx() {
        return FluidAmountValueBox.AMOUNT_Y_PIXELS - FluidAmountValueBox.AMOUNT_SCALE * FACE_PX / 2.0F;
    }

    private static float bucketHalfPx() {
        return FACE_PX * FluidAmountValueBox.FILTER_SCALE * FLAT_ITEM_SCALE / 2.0F;
    }
}
