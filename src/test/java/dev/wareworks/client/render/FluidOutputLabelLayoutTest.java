package dev.wareworks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FluidOutputLabelLayoutTest {
    private static final float EPSILON = 1.0E-4F;

    @Test
    void theBandLiesUnderTheBucketWhichLiesUnderTheNumber() {
        assertTrue(FluidOutputLabelLayout.bucketTopPx() < FluidOutputLabelLayout.amountBottomPx(),
                "Create's bucket must stay under the number's box");
        assertTrue(FluidOutputLabelLayout.LABEL_TOP_PX < FluidOutputLabelLayout.bucketBottomPx(),
                "the label band must stay under the bucket");
        assertTrue(FluidOutputLabelLayout.LABEL_BOTTOM_PX > 0, "the label band must stay on the face");
        assertTrue(FluidOutputLabelLayout.amountBottomPx() - FluidOutputLabelLayout.bucketTopPx() < 1.5F,
                "if the boxes ever leave room between them, the label belongs there (the owner's 'under the number')");
    }

    @Test
    void aShortNameIsDrawnAtTheBandsFullHeight() {
        float scale = FluidOutputLabelLayout.scale(20);
        assertEquals(FluidOutputLabelLayout.maxScale(), scale, EPSILON);
        assertEquals(FluidOutputLabelLayout.LABEL_TOP_PX - FluidOutputLabelLayout.LABEL_BOTTOM_PX,
                FluidOutputLabelLayout.heightPx(scale), EPSILON);
        assertTrue(FluidOutputLabelLayout.widthPx(20, scale) <= FluidOutputLabelLayout.MAX_WIDTH_PX);
    }

    @Test
    void aLongNameIsScaledDownToTheFaceWidth() {
        // "Schokolade" is about 52 units in the default font.
        int units = 52;
        float scale = FluidOutputLabelLayout.scale(units);
        assertTrue(scale < FluidOutputLabelLayout.maxScale());
        assertTrue(scale >= FluidOutputLabelLayout.MIN_SCALE);
        assertEquals(FluidOutputLabelLayout.MAX_WIDTH_PX, FluidOutputLabelLayout.widthPx(units, scale), EPSILON);
        assertFalse(FluidOutputLabelLayout.needsCut(units));
    }

    @Test
    void everyLabelStaysInsideTheBandAndTheFace() {
        for (int units = 0; units <= 400; units++) {
            int drawn = FluidOutputLabelLayout.needsCut(units) ? FluidOutputLabelLayout.maxTextUnits() : units;
            float scale = FluidOutputLabelLayout.scale(drawn);
            float half = FluidOutputLabelLayout.heightPx(scale) / 2.0F;
            assertTrue(FluidOutputLabelLayout.centerYPx() - half >= FluidOutputLabelLayout.LABEL_BOTTOM_PX - EPSILON);
            assertTrue(FluidOutputLabelLayout.centerYPx() + half <= FluidOutputLabelLayout.LABEL_TOP_PX + EPSILON);
            float width = FluidOutputLabelLayout.widthPx(drawn, scale);
            assertTrue(width <= FluidOutputLabelLayout.MAX_WIDTH_PX + EPSILON, "units " + units + " width " + width);
            assertTrue(FluidOutputLabelLayout.CENTER_X_PX - width / 2 >= 0);
            assertTrue(FluidOutputLabelLayout.CENTER_X_PX + width / 2 <= FluidOutputLabelLayout.FACE_PX);
        }
    }

    @Test
    void aNameTooWideAtTheSmallestScaleIsCut() {
        int max = FluidOutputLabelLayout.maxTextUnits();
        assertFalse(FluidOutputLabelLayout.needsCut(max));
        assertTrue(FluidOutputLabelLayout.needsCut(max + 1));
        assertEquals(FluidOutputLabelLayout.MIN_SCALE, FluidOutputLabelLayout.scale(max + 50), EPSILON);
    }
}
