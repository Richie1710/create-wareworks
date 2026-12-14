package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.production.StationTankFaces.Face;

/**
 * Which of a production station's two tank compartments a face drains (issue #70, ADR-093): never the aisle face; one
 * bound compartment on every other face; two bound compartments split, the first at the back and the bottom, the
 * second at the left, the right and the top, as seen from the aisle. Every face against every bound combination.
 */
class StationTankFacesTest {
    private static final OptionalInt NONE = OptionalInt.empty();
    private static final OptionalInt FIRST = OptionalInt.of(0);
    private static final OptionalInt SECOND = OptionalInt.of(1);

    @Test
    void theAisleFaceNeverDrains() {
        assertEquals(NONE, StationTankFaces.compartmentAt(Face.AISLE, false, false));
        assertEquals(NONE, StationTankFaces.compartmentAt(Face.AISLE, true, false));
        assertEquals(NONE, StationTankFaces.compartmentAt(Face.AISLE, false, true));
        assertEquals(NONE, StationTankFaces.compartmentAt(Face.AISLE, true, true));
    }

    @Test
    void nothingBoundDrainsNothing() {
        for (Face face : Face.values())
            assertEquals(NONE, StationTankFaces.compartmentAt(face, false, false), face.name());
    }

    @Test
    void onlyTheFirstBoundDrainsItOnEveryOtherFace() {
        for (Face face : Face.values())
            assertEquals(face == Face.AISLE ? NONE : FIRST, StationTankFaces.compartmentAt(face, true, false),
                    face.name());
    }

    @Test
    void onlyTheSecondBoundDrainsItOnEveryOtherFace() {
        for (Face face : Face.values())
            assertEquals(face == Face.AISLE ? NONE : SECOND, StationTankFaces.compartmentAt(face, false, true),
                    face.name());
    }

    @Test
    void bothBoundSplitBackAndBottomFromLeftRightAndTop() {
        assertEquals(FIRST, StationTankFaces.compartmentAt(Face.BACK, true, true));
        assertEquals(FIRST, StationTankFaces.compartmentAt(Face.BOTTOM, true, true));
        assertEquals(SECOND, StationTankFaces.compartmentAt(Face.LEFT, true, true));
        assertEquals(SECOND, StationTankFaces.compartmentAt(Face.RIGHT, true, true));
        assertEquals(SECOND, StationTankFaces.compartmentAt(Face.TOP, true, true));
        assertEquals(NONE, StationTankFaces.compartmentAt(Face.AISLE, true, true));
    }
}
