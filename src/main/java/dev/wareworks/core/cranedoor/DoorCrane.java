package dev.wareworks.core.cranedoor;

/**
 * One stacker crane as one crane door stack sees it ({@link CraneDoorOpening}).
 *
 * @param along         signed distance in blocks of the crane's drawn cell centre from the door cell centre, on the
 *                      door's travel axis
 * @param across        horizontal distance across the travel axis
 * @param base          the crane's rail-cell y minus the stack's bottom cell y
 * @param mastHeight    the crane's mast height H, at least 1
 * @param alongVelocity blocks per tick along the axis (drawn position at this tick minus at the last)
 */
public record DoorCrane(double along, double across, int base, int mastHeight, double alongVelocity) {
    public DoorCrane {
        if (!Double.isFinite(along) || !Double.isFinite(across) || !Double.isFinite(alongVelocity))
            throw new IllegalArgumentException("distances and velocity must be finite: " + along + ", " + across + ", "
                    + alongVelocity);
        if (mastHeight < 1)
            throw new IllegalArgumentException("mastHeight must be at least 1: " + mastHeight);
    }
}
