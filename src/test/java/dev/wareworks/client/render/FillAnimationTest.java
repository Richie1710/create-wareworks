package dev.wareworks.client.render;

import static dev.wareworks.client.render.ModelJson.array;
import static dev.wareworks.client.render.ModelJson.number;
import static dev.wareworks.client.render.ModelJson.object;
import static dev.wareworks.client.render.ModelJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The filling station's fill cycle as the client draws it (ADR-095 R8): {@code count} cycles of 20 ticks from the pour,
 * the empty container under a stream for ticks 0-14, the filled one for 15-19, then the input's next container again.
 * Strings stand in for the item stacks, which the pure timing never looks into.
 */
class FillAnimationTest {
    private static final String EMPTY = "bucket";
    private static final String FILLED = "water_bucket";
    private static final String INPUT = "next_bucket";
    private static final long START = 1000L;
    private static final Path MODEL =
            Path.of("src/main/resources/assets/wareworks/models/block/fluid_filling_station/block.json");

    private static FillAnimation.Frame<String> at(int count, long gameTime, float partial) {
        return FillAnimation.frame(START, count, EMPTY, FILLED, INPUT, gameTime, partial);
    }

    @Test
    void aCycleIsTwentyTicksWithFifteenOfStream() {
        assertEquals(20, FillAnimation.CYCLE_TICKS);
        assertEquals(15, FillAnimation.STREAM_TICKS);
        assertEquals(60L, FillAnimation.durationTicks(3));
        assertEquals(0L, FillAnimation.durationTicks(0));
    }

    @Test
    void theEmptyContainerStandsUnderTheStreamForTicksZeroToFourteen() {
        for (int tick = 0; tick < 15; tick++) {
            FillAnimation.Frame<String> frame = at(1, START + tick, 0.0F);
            assertEquals(EMPTY, frame.shown(), "tick " + tick);
            assertTrue(frame.streaming(), "tick " + tick);
            assertEquals(tick / 15.0F, frame.streamProgress(), 1.0E-6F, "tick " + tick);
        }
        assertEquals(14.5F / 15.0F, at(1, START + 14, 0.5F).streamProgress(), 1.0E-6F);
    }

    @Test
    void theFilledContainerShowsForTicksFifteenToNineteen() {
        for (int tick = 15; tick < 20; tick++) {
            FillAnimation.Frame<String> frame = at(1, START + tick, 0.0F);
            assertEquals(FILLED, frame.shown(), "tick " + tick);
            assertFalse(frame.streaming(), "tick " + tick);
        }
        assertEquals(FILLED, at(1, START + 19, 0.99F).shown());
    }

    @Test
    void threeContainersRunThreeCyclesOfSixtyTicks() {
        assertEquals(EMPTY, at(3, START + 20, 0.0F).shown());
        assertTrue(at(3, START + 20, 0.0F).streaming());
        assertEquals(FILLED, at(3, START + 35, 0.0F).shown());
        assertEquals(EMPTY, at(3, START + 40, 0.0F).shown());
        assertEquals(5.0F / 15.0F, at(3, START + 45, 0.0F).streamProgress(), 1.0E-6F);
        assertEquals(FILLED, at(3, START + 59, 0.5F).shown());
        assertEquals(INPUT, at(3, START + 60, 0.0F).shown());
    }

    @Test
    void afterTheWindowTheInputsContainerShows() {
        FillAnimation.Frame<String> after = at(1, START + 20, 0.0F);
        assertEquals(INPUT, after.shown());
        assertFalse(after.streaming());
        assertEquals(0.0F, after.streamProgress());
        assertEquals(INPUT, at(2, START + 5000, 0.3F).shown());
    }

    @Test
    void beforeThePourOrWithoutOneTheInputsContainerShows() {
        assertEquals(INPUT, at(1, START - 1, 0.0F).shown());
        assertEquals(INPUT, at(0, START + 3, 0.0F).shown());
        assertFalse(at(0, START + 3, 0.0F).streaming());
    }

    @Test
    void withAnEmptyInputNothingShowsAfterTheWindow() {
        FillAnimation.Frame<String> after = FillAnimation.frame(START, 1, EMPTY, FILLED, null, START + 25, 0.0F);
        assertEquals(null, after.shown());
        assertFalse(after.streaming());
    }

    @Test
    void theStreamSwellsToOnePixelAndBack() {
        assertEquals(0.0F, FillAnimation.streamWidthPx(0.0F), 1.0E-6F);
        assertEquals(1.0F, FillAnimation.streamWidthPx(0.5F), 1.0E-6F);
        assertEquals(0.75F, FillAnimation.streamWidthPx(0.25F), 1.0E-6F);
        assertEquals(0.0F, FillAnimation.streamWidthPx(1.0F), 1.0E-6F);
        assertEquals(0.0F, FillAnimation.streamWidthPx(-1.0F), 1.0E-6F);
        assertEquals(0.0F, FillAnimation.streamWidthPx(2.0F), 1.0E-6F);
    }

    /**
     * The renderer's anchors against the hand-made model: the stream leaves the nozzle tip's lower face, the container
     * stands on the grate's top, and both stay inside the open chamber behind the solid body the crane's arm stops in.
     */
    @Test
    void theContainerAndTheStreamStayInsideTheChamber() throws IOException {
        Map<String, Object> tip = element("nozzle_tip");
        Map<String, Object> grate = element("grate");
        Map<String, Object> body = element("body");
        Map<String, Object> roof = element("roof");
        Map<String, Object> west = element("wall_west");
        Map<String, Object> east = element("wall_east");
        assertEquals(from(tip, 1), FluidFillingStationRenderer.NOZZLE_TIP_Y_PX, 1.0E-6F);
        assertEquals(to(grate, 1), FluidFillingStationRenderer.GRATE_TOP_Y_PX, 1.0E-6F);
        assertEquals((from(tip, 0) + to(tip, 0)) / 2.0F, FluidFillingStationRenderer.STREAM_X_PX, 1.0E-6F);
        assertEquals((from(tip, 2) + to(tip, 2)) / 2.0F, FluidFillingStationRenderer.CONTAINER_Z_PX, 1.0E-6F);

        float scale = CraneModelLayout.ITEM_SCALE;
        float flatHalfDepth = CraneModelLayout.FLAT_ITEM_THICKNESS_PX * scale / 2.0F;
        float blockHalf = CraneModelLayout.BLOCK_ITEM_SIZE_PX * scale / 2.0F;
        float halfDepth = Math.max(flatHalfDepth, blockHalf);
        float halfWidth = CraneModelLayout.PIXELS_PER_BLOCK * scale / 2.0F;
        float tallest = CraneModelLayout.PIXELS_PER_BLOCK * scale;
        assertTrue(FluidFillingStationRenderer.CONTAINER_Z_PX - halfDepth >= to(body, 2),
                "the container stands behind the body the arm stops in");
        assertTrue(FluidFillingStationRenderer.CONTAINER_Z_PX + halfDepth <= 16.0F, "the container stays in the block");
        assertTrue(FluidFillingStationRenderer.STREAM_X_PX - halfWidth >= to(west, 0)
                && FluidFillingStationRenderer.STREAM_X_PX + halfWidth <= from(east, 0), "between the side walls");
        assertTrue(FluidFillingStationRenderer.GRATE_TOP_Y_PX + tallest < FluidFillingStationRenderer.NOZZLE_TIP_Y_PX,
                "the tallest container stays under the nozzle, so the stream is always seen");
        assertTrue(FluidFillingStationRenderer.NOZZLE_TIP_Y_PX < from(roof, 1));
    }

    private static Map<String, Object> element(String name) throws IOException {
        List<Object> elements = array(read(MODEL).get("elements"));
        for (Object element : elements) {
            Map<String, Object> fields = object(element);
            if (name.equals(fields.get("name")))
                return fields;
        }
        throw new AssertionError("no element " + name + " in " + MODEL);
    }

    private static float from(Map<String, Object> element, int axis) {
        return (float) number(array(element.get("from")).get(axis));
    }

    private static float to(Map<String, Object> element, int axis) {
        return (float) number(array(element.get("to")).get(axis));
    }
}
