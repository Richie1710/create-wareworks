package dev.wareworks.core.production;

import java.util.OptionalInt;

/**
 * Which of a production station's two tank compartments a face of the station drains (issue #70, ADR-093). Faces are
 * named as seen from the aisle looking at the station, so the rule is the same at every facing; the mapping from a
 * world direction is {@code content.station.StationTankSides}.
 * <ul>
 * <li>The aisle face never drains: the crane pours there and a pipe must never stand in its lane.</li>
 * <li>One bound compartment drains on every other face.</li>
 * <li>Two bound compartments split the faces: the first drains only at the back and the bottom, the second only at the
 * left, the right and the top. A pump on one face therefore never hangs on the other fluid, and a mixer can be given
 * both.</li>
 * </ul>
 */
public final class StationTankFaces {
    /** A face of the station, seen from the aisle. */
    public enum Face {
        AISLE, BACK, BOTTOM, LEFT, RIGHT, TOP
    }

    private StationTankFaces() {
    }

    /**
     * The compartment {@code face} drains, or empty when it drains none.
     *
     * @param firstBound  whether compartment 0 holds a fluid
     * @param secondBound whether compartment 1 holds a fluid
     */
    public static OptionalInt compartmentAt(Face face, boolean firstBound, boolean secondBound) {
        if (face == Face.AISLE)
            return OptionalInt.empty();
        if (firstBound && secondBound)
            return OptionalInt.of(face == Face.BACK || face == Face.BOTTOM ? 0 : 1);
        if (firstBound)
            return OptionalInt.of(0);
        if (secondBound)
            return OptionalInt.of(1);
        return OptionalInt.empty();
    }
}
