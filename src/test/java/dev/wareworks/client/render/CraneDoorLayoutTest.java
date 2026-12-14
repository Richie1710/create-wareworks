package dev.wareworks.client.render;

import static dev.wareworks.client.render.ModelJson.array;
import static dev.wareworks.client.render.ModelJson.number;
import static dev.wareworks.client.render.ModelJson.object;
import static dev.wareworks.client.render.ModelJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.cranedoor.CraneDoorOpening;
import dev.wareworks.core.cranedoor.DoorCrane;

/**
 * The crane door's curtain models and the numbers the renderer draws them with (issue #64, design §5.2, §5.3): at
 * most one pixel deep, an open top lip of at most one pixel that clears the mast cap, a crane that cannot reach a
 * closed curtain outside the fixed rule's distance, a door block model that draws nothing, and Create textures only.
 */
class CraneDoorLayoutTest {
    private static final Path BLOCK_MODELS = Path.of("src/main/resources/assets/wareworks/models/block");
    private static final Path DOOR = BLOCK_MODELS.resolve("crane_door");
    private static final Path SILL = BLOCK_MODELS.resolve("crane_door_sill");
    private static final Path CRANE = BLOCK_MODELS.resolve("stacker_crane");
    private static final List<String> CURTAIN_MODELS = List.of("curtain", "slat", "lip");
    /** The crane's moving parts (the dock's own block and item models stand still and are not the machine). */
    private static final List<String> CRANE_PARTS = List.of("base", "wheel", "mast_segment", "mast_top", "hoist_belt",
            "carriage", "arm_outer", "arm_inner", "grabber", "status_lamp", "beacon_mount", "beacon_dome",
            "tank_shell", "tank_hose_base", "tank_hose", "tank_hose_carriage_right", "tank_hose_carriage_left",
            "tank_hose_outer", "tank_hose_inner", "tank_nozzle");
    /** The Crane Beacon's models in the mast cap's frame (issue #65): solid parts, glow and beam. */
    private static final List<String> BEACON_PARTS = List.of("beacon_mount", "beacon_dome", "beacon_glow",
            "beacon_beam");
    private static final double PX = 16.0;
    private static final double EPSILON = 1.0E-6;
    private static final int X = 0;
    private static final int Y = 1;
    private static final int Z = 2;
    private static final int MAX_MAST = 64;

    @Test
    void curtainsAreAtMostOnePixelDeep() throws IOException {
        assertTrue(CraneDoorLayout.CURTAIN_INSET_PX + CraneDoorLayout.CURTAIN_DEPTH_PX <= 1.0F + EPSILON,
                "inset and depth together stay inside one pixel from the face");
        assertTrue(CraneDoorLayout.CURTAIN_INSET_PX > 0.0F, "the outer face is set back from the cell face");
        for (String name : CURTAIN_MODELS) {
            for (Object element : elements(DOOR.resolve(name + ".json"))) {
                double[] from = corner(element, "from");
                double[] to = corner(element, "to");
                String where = name + "/" + object(element).get("name");
                double near = Math.min(from[Z], to[Z]);
                double far = Math.max(from[Z], to[Z]);
                assertTrue(far - near <= 1.0 + EPSILON, where + " is deeper than one pixel");
                assertTrue(near >= CraneDoorLayout.CURTAIN_INSET_PX - EPSILON, where + " reaches the cell face");
                assertTrue(far <= 1.0 + EPSILON, where + " lies further than one pixel from the face");
                assertEquals(0.0, Math.min(from[X], to[X]), EPSILON, where + " spans the whole cell width");
                assertEquals(PX, Math.max(from[X], to[X]), EPSILON, where + " spans the whole cell width");
            }
        }
        assertEquals(PX, extent(DOOR.resolve("curtain.json"), Y), EPSILON, "a curtain is one block tall");
        assertEquals(CraneDoorLayout.SLAT_HEIGHT_PX, extent(DOOR.resolve("slat.json"), Y), EPSILON,
                "one slat is SLAT_HEIGHT_PX tall");
        assertEquals(0.0, PX % CraneDoorLayout.SLAT_HEIGHT_PX, EPSILON, "a block holds whole slats");
    }

    @Test
    void theOpenLipIsAtMostOnePixel() throws IOException {
        assertTrue(CraneDoorLayout.OPEN_LIP_PX <= 1.0F, "the visible top edge of an open door is at most 1 px");
        assertEquals(CraneDoorLayout.OPEN_LIP_PX, extent(DOOR.resolve("lip.json"), Y), EPSILON,
                "the lip model is the open lip");
        for (Object element : elements(DOOR.resolve("lip.json")))
            assertEquals(0.0, Math.min(corner(element, "from")[Y], corner(element, "to")[Y]), EPSILON,
                    "the lip stands on its own bottom");
    }

    @Test
    void theLipClearsTheMastTop() throws IOException {
        double capHeight = extent(CRANE.resolve("mast_top.json"), Y) / PX;
        assertEquals(CraneModelLayout.MAST_TOP_HEIGHT_PX / PX, capHeight, EPSILON, "the mast cap is 7 px tall");
        for (int mast = 1; mast <= MAX_MAST; mast++) {
            double openBottom = mast + 1 - CraneDoorLayout.OPEN_LIP_PX / PX;
            assertTrue(openBottom >= CraneModelLayout.mastTopY(mast) + capHeight - EPSILON,
                    "a door of H+1 = " + (mast + 1) + " cells, open, clears the mast cap of H = " + mast);
        }
        // Issue #65: a fitted Crane Beacon changes no door. Every part of it, glow and beam included, ends at or below
        // the cap's own line in the cap's frame, so the same open lip clears it.
        for (String part : BEACON_PARTS) {
            double top = top(CRANE.resolve(part + ".json")) / PX;
            for (int mast = 1; mast <= MAX_MAST; mast++) {
                double openBottom = mast + 1 - CraneDoorLayout.OPEN_LIP_PX / PX;
                assertTrue(openBottom >= CraneModelLayout.mastTopY(mast) + top - EPSILON,
                        "a door of H+1 = " + (mast + 1) + " cells, open, clears the beacon's " + part + " of H = " + mast);
            }
        }
    }

    /** Highest point of all elements of {@code path}, in pixels of its own frame. */
    private static double top(Path path) throws IOException {
        double high = -Double.MAX_VALUE;
        for (Object element : elements(path))
            high = Math.max(high, Math.max(corner(element, "from")[Y], corner(element, "to")[Y]));
        return high;
    }

    @Test
    void aCraneReachesTheCurtainOnlyInsideTheFullOpenDistance() throws IOException {
        double halfLength = CraneDoorLayout.craneHalfLengthPx();
        assertTrue(0.5 + halfLength / PX <= CraneDoorOpening.FULL_OPEN_DISTANCE,
                "a crane further than the full-open distance cannot reach the door cell's faces: " + halfLength);
        // The half length really is the machine's: every moving part lies within it along the travel axis ...
        for (String part : CRANE_PARTS) {
            for (Object element : elements(CRANE.resolve(part + ".json"))) {
                double[] from = corner(element, "from");
                double[] to = corner(element, "to");
                assertTrue(Math.abs(from[Z] - CraneModelLayout.BLOCK_CENTER_PX) <= halfLength + EPSILON
                        && Math.abs(to[Z] - CraneModelLayout.BLOCK_CENTER_PX) <= halfLength + EPSILON,
                        part + "/" + object(element).get("name") + " reaches past the crane's half length");
            }
        }
        // ... the wheels at every angle (the 45° copy reaches sqrt 2 times the radius) ...
        double wheelReach = CraneModelLayout.WHEEL_RADIUS_PX * Math.sqrt(2.0);
        assertTrue(CraneModelLayout.BLOCK_CENTER_PX - (CraneModelLayout.FRONT_WHEEL_Z_PX - wheelReach)
                <= halfLength + EPSILON, "the front wheel");
        assertTrue(CraneModelLayout.REAR_WHEEL_Z_PX + wheelReach - CraneModelLayout.BLOCK_CENTER_PX
                <= halfLength + EPSILON, "the rear wheel");
        // ... and the drive cog in front of the chassis.
        double cogFront = CraneModelLayout.DRIVE_COG_Z_PX
                - CraneModelLayout.DRIVE_COG_MODEL_HALF_DEPTH_PX * CraneModelLayout.DRIVE_COG_SCALE;
        assertTrue(CraneModelLayout.BLOCK_CENTER_PX - cogFront <= halfLength + EPSILON, "the drive cog");
        // Turns happen only on cell centres: the nearest centre outside the rule is two cells away, and the swing
        // stays out of the door cell from there; on the neighbour's centre the rule already holds the door open.
        assertTrue(2.0 - CraneModelLayout.TURN_SWEEP_RADIUS_PX / PX >= 0.5,
                "a crane turning two cells away does not sweep into the door cell");
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(1.0, 0.0, 0, 4, 0.0)), 5),
                "a crane turning on the neighbour cell's centre holds the door open");
    }

    /**
     * <b>A tank crane passes every door</b> (issue #70): with the tank, its hose up to the carriage at every lift in
     * quarter blocks, the carriage's hose for either arm side and the arm's hoses and nozzle retracted on both sides (a
     * crane travels with its arm in, and an extended arm reaches sideways into the racks, never along the door's line),
     * the crane is moved along the door's line in steps of a pixel past doors of every height. Wherever the fixed rule draws the door closed, no part of the tank reaches the door cell's
     * curtains; wherever it holds the door open, none reaches the open lip at the top of the stack or the sill's rail
     * and sleepers on the floor.
     */
    @Test
    void aTankCranePassesEveryDoor() throws IOException {
        List<double[]> sill = new ArrayList<>();
        for (Object element : elements(SILL.resolve("block.json")))
            sill.add(box(element));
        for (int mast = 1; mast <= 8; mast++) {
            int stack = mast + 1;
            for (int quarter = 0; quarter <= (mast - 1) * 4; quarter++) {
                double lift = quarter / 4.0;
                List<double[]> tank = tankCraneParts(lift);
                for (int step = -48; step <= 48; step++) {
                    double along = step / PX;
                    double required = CraneDoorOpening.required(List.of(new DoorCrane(along, 0.0, 0, mast, 0.0)), stack);
                    for (double[] part : tank) {
                        double[] placed = part.clone();
                        placed[2] += along * PX;
                        placed[5] += along * PX;
                        String where = "mast " + mast + ", lift " + lift + ", along " + along;
                        if (required < 1.0) {
                            for (double[] curtain : List.of(
                                    new double[] {0, 0, CraneDoorLayout.CURTAIN_INSET_PX, PX, stack * PX,
                                            CraneDoorLayout.CURTAIN_INSET_PX + CraneDoorLayout.CURTAIN_DEPTH_PX},
                                    new double[] {0, 0, PX - CraneDoorLayout.CURTAIN_INSET_PX
                                            - CraneDoorLayout.CURTAIN_DEPTH_PX, PX, stack * PX,
                                            PX - CraneDoorLayout.CURTAIN_INSET_PX}))
                                assertTrue(!overlaps(placed, curtain), "a closed curtain cuts the tank crane at " + where);
                        } else {
                            double lipBottom = stack * PX - CraneDoorLayout.OPEN_LIP_PX;
                            assertTrue(placed[4] <= lipBottom + EPSILON, "the open lip cuts the tank crane at " + where);
                            for (double[] rail : sill)
                                assertTrue(!overlaps(placed, rail), "the sill cuts the tank crane at " + where);
                        }
                    }
                }
            }
        }
    }

    /**
     * The tank crane's own parts at carriage level {@code lift} (blocks), arm retracted, in pixels of the crane's frame:
     * the carriage's hose of both arm sides, and the arm's hoses and nozzle on the right and turned half around for the
     * left. A tank crane draws no drive cog.
     */
    private static List<double[]> tankCraneParts(double lift) throws IOException {
        List<double[]> parts = new ArrayList<>();
        for (String part : List.of("tank_shell", "tank_hose_base"))
            for (Object element : elements(CRANE.resolve(part + ".json")))
                parts.add(box(element));
        double hoseTop = CraneModelLayout.TANK_HOSE_BASE_Y_PX + CraneModelLayout.tankHoseLength(lift) * PX;
        for (Object element : elements(CRANE.resolve("tank_hose.json"))) {
            double[] hose = box(element);
            hose[1] = CraneModelLayout.TANK_HOSE_BASE_Y_PX;
            hose[4] = hoseTop;
            if (hoseTop > hose[1])
                parts.add(hose);
        }
        for (String part : List.of("tank_hose_carriage_right", "tank_hose_carriage_left"))
            for (Object element : elements(CRANE.resolve(part + ".json")))
                parts.add(lifted(box(element), lift));
        for (String part : List.of("tank_hose_outer", "tank_hose_inner", "tank_nozzle"))
            for (Object element : elements(CRANE.resolve(part + ".json"))) {
                double[] right = lifted(box(element), lift);
                parts.add(right);
                // The left side's arm is the right one turned half around the block's vertical centre line.
                parts.add(new double[] {PX - right[3], right[1], PX - right[5], PX - right[0], right[4], PX - right[2]});
            }
        return parts;
    }

    /** {@code box} raised by {@code lift} blocks. */
    private static double[] lifted(double[] box, double lift) {
        box[1] += lift * PX;
        box[4] += lift * PX;
        return box;
    }

    /** {@code element} as {@code {minX, minY, minZ, maxX, maxY, maxZ}} in pixels. */
    private static double[] box(Object element) {
        double[] from = corner(element, "from");
        double[] to = corner(element, "to");
        return new double[] {Math.min(from[X], to[X]), Math.min(from[Y], to[Y]), Math.min(from[Z], to[Z]),
                Math.max(from[X], to[X]), Math.max(from[Y], to[Y]), Math.max(from[Z], to[Z])};
    }

    private static boolean overlaps(double[] a, double[] b) {
        for (int axis = 0; axis < 3; axis++)
            if (Math.min(a[axis + 3], b[axis + 3]) - Math.max(a[axis], b[axis]) <= EPSILON)
                return false;
        return true;
    }

    @Test
    void theDoorBlockModelDrawsNothing() throws IOException {
        Map<String, Object> model = read(DOOR.resolve("block.json"));
        assertTrue(array(model.get("elements")).isEmpty(), "the door block model draws nothing: the renderer does");
        assertTrue(object(model.get("textures")).containsKey("particle"), "it still names a particle texture");
    }

    @Test
    void onlyCreateTextures() throws IOException {
        for (Path model : List.of(DOOR.resolve("block.json"), DOOR.resolve("item.json"), DOOR.resolve("curtain.json"),
                DOOR.resolve("slat.json"), DOOR.resolve("lip.json"), SILL.resolve("block.json"),
                SILL.resolve("item.json"))) {
            Map<String, Object> fields = read(model);
            for (Map.Entry<String, Object> texture : object(fields.getOrDefault("textures", Map.of())).entrySet()) {
                String reference = String.valueOf(texture.getValue());
                assertTrue(reference.startsWith("create:") || reference.startsWith("#"),
                        model + " uses the texture " + reference + ", which is not Create's");
            }
            for (Object element : array(fields.getOrDefault("elements", List.of()))) {
                for (Object face : object(object(element).get("faces")).values()) {
                    String reference = String.valueOf(object(face).get("texture"));
                    assertTrue(reference.startsWith("create:") || reference.startsWith("#"),
                            model + " uses the texture " + reference + ", which is not Create's");
                }
            }
        }
    }

    private static List<Object> elements(Path path) throws IOException {
        List<Object> elements = array(read(path).get("elements"));
        assertTrue(!elements.isEmpty(), path + " has no elements");
        return elements;
    }

    private static double[] corner(Object element, String key) {
        List<Object> values = array(object(element).get(key));
        return new double[] {number(values.get(X)), number(values.get(Y)), number(values.get(Z))};
    }

    /** Size of all elements of {@code path} together along {@code axis}, in pixels. */
    private static double extent(Path path, int axis) throws IOException {
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        for (Object element : elements(path)) {
            double[] from = corner(element, "from");
            double[] to = corner(element, "to");
            low = Math.min(low, Math.min(from[axis], to[axis]));
            high = Math.max(high, Math.max(from[axis], to[axis]));
        }
        return high - low;
    }
}
