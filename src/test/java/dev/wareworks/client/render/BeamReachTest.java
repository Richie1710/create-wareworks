package dev.wareworks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** {@link BeamReach}: the Crane Beacon's beam ends at the first block that stops light (ADR-092). */
class BeamReachTest {
    private static final double MAX = 3.0;
    private static final double EPSILON = 1.0E-9;

    /** Cells listed as {@code x * 1000 + z} stop the beam. */
    private static BeamReach.Cells walls(Integer... cells) {
        Set<Integer> solid = Set.of(cells);
        return (x, z) -> solid.contains(x * 1000 + z);
    }

    @Test
    void openAirGivesTheFullLength() {
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, 1.0, 0.0, MAX, walls()), EPSILON);
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, 0.0, -1.0, MAX, walls()), EPSILON);
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, 0.6, -0.8, MAX, walls()), EPSILON);
    }

    @Test
    void aWallOneAndAHalfBlocksAwayEndsTheBeamThere() {
        // From the centre of cell 0 east: cell 1 is air, cell 2's west face lies 1.5 blocks away.
        assertEquals(1.5, BeamReach.reach(0.5, 0.5, 1.0, 0.0, MAX, walls(2 * 1000)), EPSILON);
        // West, the same wall mirrored (cell -2's east face is at x = -1).
        assertEquals(1.5, BeamReach.reach(0.5, 0.5, -1.0, 0.0, MAX, walls(-2 * 1000)), EPSILON);
        // North (towards -z) a wall right beside the dome: half a block.
        assertEquals(0.5, BeamReach.reach(0.5, 0.5, 0.0, -1.0, MAX, walls(-1)), EPSILON);
    }

    @Test
    void aWallInTheDomesOwnCellLeavesNoBeam() {
        assertEquals(0.0, BeamReach.reach(0.5, 0.5, 1.0, 0.0, MAX, walls(0)), EPSILON);
        assertEquals(0.0, BeamReach.reach(-3.25, 7.75, 0.3, 0.7, MAX, walls(-4 * 1000 + 7)), EPSILON);
    }

    @Test
    void aWallBeyondTheBeamDoesNotShortenIt() {
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, 1.0, 0.0, MAX, walls(4 * 1000)), EPSILON);
        // The wall's face at exactly the beam's length.
        assertEquals(MAX, BeamReach.reach(0.0, 0.5, 1.0, 0.0, MAX, walls(3 * 1000)), EPSILON);
    }

    @Test
    void cellsThatDoNotStopLightLetItPass() {
        // Glass or water: the caller's predicate says no, so the beam has its full length.
        BeamReach.Cells glass = (x, z) -> false;
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, 1.0, 0.0, MAX, glass), EPSILON);
        // A wall behind the glass still stops it.
        assertEquals(2.5, BeamReach.reach(0.5, 0.5, 0.0, 1.0, MAX, walls(3)), EPSILON);
    }

    @Test
    void diagonalBeamsStopAtTheFaceTheyHit() {
        double d = Math.sqrt(0.5);
        // North-east from the centre through the corner of cells (1, 0) and (0, -1): both are air, cell (1, -1) is
        // a wall entered at the corner, sqrt(0.5) away.
        assertEquals(d, BeamReach.reach(0.5, 0.5, 1.0, -1.0, MAX, walls(1000 - 1)), EPSILON);
        // Through a corner where one side cell is a wall: light does not slip between them.
        assertEquals(d, BeamReach.reach(0.5, 0.5, 1.0, -1.0, MAX, walls(1000)), EPSILON);
        // A shallow angle: east-north-east, hits the west face of cell 2 at x = 2.
        double dx = Math.cos(Math.toRadians(20.0));
        double dz = -Math.sin(Math.toRadians(20.0));
        assertEquals(1.5 / dx, BeamReach.reach(0.5, 0.5, dx, dz, MAX, walls(2 * 1000, 2 * 1000 - 1)), EPSILON);
        // The same ray with only cell (2, 0) a wall: at x = 2 the ray is at z = 0.5 - 1.5 tan 20 = -0.046, in cell
        // (2, -1), which is air; the ray crosses z = 0 at x = 0.5 + 0.5 / tan 20 = 1.874 before that.
        assertEquals(MAX, BeamReach.reach(0.5, 0.5, dx, dz, MAX, walls(2 * 1000)), EPSILON);
    }

    @Test
    void theDirectionNeedNotBeNormalised() {
        assertEquals(1.5, BeamReach.reach(0.5, 0.5, 7.0, 0.0, MAX, walls(2 * 1000)), EPSILON);
        assertEquals(0.0, BeamReach.reach(0.5, 0.5, 1.0, 0.0, 0.0, walls()), EPSILON);
    }
}
