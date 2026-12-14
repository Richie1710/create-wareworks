package dev.wareworks.client.render;

/**
 * How far the Crane Beacon's beam reaches before the first block that stops light (crane lights, issue #65, ADR-092):
 * the beam is drawn geometry, so without this it would poke through a wall and shine out on the other side. Pure Java
 * on a horizontal grid of whole-block cells, so {@code BeamReachTest} pins it without a level; the renderer answers
 * {@link Cells#stops} from the world.
 * <p>
 * The ray is walked cell by cell (a grid traversal: each step crosses exactly one cell boundary, the nearer of the next
 * x and z boundaries), so it neither skips a thin corner nor costs more than a handful of steps for a beam a few
 * blocks long. A ray that passes exactly through a cell corner enters both side cells first, so light does not slip
 * diagonally between two blocks that touch at an edge.
 */
public final class BeamReach {
    /** Answers whether a cell stops the beam. Implementations are reused across frames (no allocation per frame). */
    @FunctionalInterface
    public interface Cells {
        /** Whether the cell at block {@code x}, {@code z} (the beam's height is the caller's business) stops light. */
        boolean stops(int x, int z);
    }

    private BeamReach() {
    }

    /**
     * The length of the beam that starts at {@code x}, {@code z} and points along {@code dirX}, {@code dirZ} (any
     * length but not zero), up to {@code maxLength}: the distance to the boundary of the first cell that
     * {@link Cells#stops stops} it, {@code 0} when the start's own cell does, {@code maxLength} when nothing does.
     */
    public static double reach(double x, double z, double dirX, double dirZ, double maxLength, Cells cells) {
        if (!(maxLength > 0.0) || !Double.isFinite(x) || !Double.isFinite(z))
            return 0.0;
        int cellX = (int) Math.floor(x);
        int cellZ = (int) Math.floor(z);
        if (cells.stops(cellX, cellZ))
            return 0.0;
        double norm = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (!(norm > 0.0) || !Double.isFinite(norm))
            return maxLength;
        double dx = dirX / norm;
        double dz = dirZ / norm;
        int stepX = dx > 0.0 ? 1 : -1;
        int stepZ = dz > 0.0 ? 1 : -1;
        double deltaX = dx == 0.0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double deltaZ = dz == 0.0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);
        double nextX = dx == 0.0 ? Double.POSITIVE_INFINITY
                : (dx > 0.0 ? cellX + 1.0 - x : x - cellX) * deltaX;
        double nextZ = dz == 0.0 ? Double.POSITIVE_INFINITY
                : (dz > 0.0 ? cellZ + 1.0 - z : z - cellZ) * deltaZ;
        while (true) {
            double t;
            if (nextX < nextZ) {
                t = nextX;
                if (!(t < maxLength))
                    return maxLength;
                cellX += stepX;
                nextX += deltaX;
            } else if (nextZ < nextX) {
                t = nextZ;
                if (!(t < maxLength))
                    return maxLength;
                cellZ += stepZ;
                nextZ += deltaZ;
            } else {
                // Exactly through a corner: both side cells first, then the diagonal one.
                t = nextX;
                if (!(t < maxLength))
                    return maxLength;
                if (cells.stops(cellX + stepX, cellZ) || cells.stops(cellX, cellZ + stepZ))
                    return t;
                cellX += stepX;
                cellZ += stepZ;
                nextX += deltaX;
                nextZ += deltaZ;
            }
            if (cells.stops(cellX, cellZ))
                return t;
        }
    }
}
