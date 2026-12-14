package dev.wareworks.content.station;

import java.util.Optional;

import dev.wareworks.core.production.StationTankFaces;
import dev.wareworks.core.production.StationTankFaces.Face;
import net.minecraft.core.Direction;

/**
 * Names a world side of a production station as a {@link StationTankFaces.Face}, seen from the aisle looking at the
 * station (issue #70, ADR-093): the aisle side is {@link Face#AISLE}, its opposite {@link Face#BACK}, down
 * {@link Face#BOTTOM}, up {@link Face#TOP}, and left and right are the observer's while standing in the aisle facing
 * the station. The station's fluid capability goes through this and never through absolute directions, so the tank
 * rule is the same at every facing.
 */
public final class StationTankSides {
    private StationTankSides() {
    }

    /**
     * The face {@code side} is for a station whose aisle side is {@code aisle}; empty only for a vertical {@code aisle}
     * and a horizontal {@code side} beside it, which a station never has.
     */
    public static Optional<Face> faceOf(Direction side, Direction aisle) {
        if (side == aisle)
            return Optional.of(Face.AISLE);
        if (side == aisle.getOpposite())
            return Optional.of(Face.BACK);
        if (side == Direction.DOWN)
            return Optional.of(Face.BOTTOM);
        if (side == Direction.UP)
            return Optional.of(Face.TOP);
        if (aisle.getAxis().isVertical())
            return Optional.empty();
        // The observer stands in the aisle and looks towards the station, i.e. along aisle.getOpposite(): their left is
        // that direction turned counter-clockwise, which is the aisle side turned clockwise.
        if (side == aisle.getClockWise())
            return Optional.of(Face.LEFT);
        return Optional.of(Face.RIGHT);
    }
}
