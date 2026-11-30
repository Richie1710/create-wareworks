package dev.wareworks.core.cranedoor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

import dev.wareworks.core.address.Heading;

/**
 * How a column of crane door blocks forms stacks (issue #64, design §5.1, §5.3), over an abstract column so it is
 * JUnit-testable. Pure functions; the client block entity reads the world into {@link Cell}s.
 * <p>
 * The lowest block of a stack (its <b>lead</b>) draws the whole stack's curtains. A sill always leads; a part leads
 * unless it stands on a sill or a part with the same axis, so a stack whose sill was removed, or whose middle part was
 * broken, is still drawn by exactly one lead per piece. Axes use {@link Heading.Axis}, {@code core}'s stand-in for
 * {@code Direction.Axis}.
 */
public final class CraneDoorStack {
    /** What a cell of the column holds, as far as a door stack cares. */
    public enum Cell {
        /** A crane door sill. */
        SILL,
        /** A crane door part. */
        PART,
        /** An open plain warehouse rail, or a stacker crane dock (owner's ruling 2026-11-27); a closed rail: OTHER. */
        RAIL,
        /** Air (looked through by the walk down). */
        AIR,
        /** Anything else. */
        OTHER
    }

    /**
     * One stack found in a column.
     *
     * @param leadOffset the lead's index in the column
     * @param height     the stack's height in cells, the lead included
     * @param below      what is directly below the lead
     */
    public record Column(int leadOffset, int height, Cell below) {
    }

    private CraneDoorStack() {
    }

    /** Whether {@code cell} is a block of a door (a sill or a part). */
    public static boolean isDoor(Cell cell) {
        return cell == Cell.SILL || cell == Cell.PART;
    }

    /**
     * Whether a cell holding {@code own} with axis {@code ownAxis} leads a stack, given what lies below it. A sill
     * always leads; a part leads unless the block below is a sill or a part with the same axis. Axes of cells that are
     * no door block may be {@code null}.
     */
    public static boolean isLead(Cell own, Cell below, Heading.Axis belowAxis, Heading.Axis ownAxis) {
        if (own == Cell.SILL)
            return true;
        if (own != Cell.PART)
            return false;
        return !(isDoor(below) && belowAxis == ownAxis);
    }

    /**
     * The lead rule for columns of any height: {@link #isLead(Cell, Cell, Heading.Axis, Heading.Axis)}, and in
     * addition a part leads again when the run of door blocks with its axis directly below it has reached the cap, so
     * a column taller than {@code max} is drawn as consecutive stacks of at most {@code max} cells and no part is left
     * as an undrawn full block (fix round 1, ruling (a)).
     *
     * @param runBelow       {@link #runBelow}: door blocks with {@code ownAxis} directly below, counted up to
     *                       {@code max}
     * @param leadAtCapBelow whether the cell {@code max} below leads a FULL stack (height {@code max}), so this cell
     *                       is the first above it; asked only when {@code runBelow == max}. A lead {@code max} below
     *                       whose stack ends early (at a sill in the run) does not count, or cells would be drawn twice
     */
    public static boolean isLead(Cell own, Cell below, Heading.Axis belowAxis, Heading.Axis ownAxis, int runBelow,
                                 BooleanSupplier leadAtCapBelow, int max) {
        if (!isLead(own, below, belowAxis, ownAxis))
            return own == Cell.PART && runBelow >= max && leadAtCapBelow.getAsBoolean();
        return true;
    }

    /**
     * How many door blocks (sill or part) with {@code axis} lie directly below a cell, walking down from
     * {@code cellBelow(1)}, at most {@code max} reads.
     */
    public static int runBelow(IntFunction<Cell> cellBelow, IntFunction<Heading.Axis> axisBelow, Heading.Axis axis,
                               int max) {
        int run = 0;
        while (run < max && isDoor(cellBelow.apply(run + 1)) && axisBelow.apply(run + 1) == axis)
            run++;
        return run;
    }

    /**
     * {@link #runBelow} of a cell, carried up from the cell directly below it: {@code runOfBelow} (that cell's own run)
     * plus one when the cell below is a door block with {@code ownAxis}, capped at {@code max}; 0 otherwise. A block
     * reads two cells per tick this way instead of the whole run below it.
     */
    public static int carriedRun(Cell below, Heading.Axis belowAxis, Heading.Axis ownAxis, int runOfBelow, int max) {
        if (!isDoor(below) || belowAxis != ownAxis)
            return 0;
        return Math.min(max, 1 + runOfBelow);
    }

    /**
     * The height of the stack led by {@code cellAt(0)}: the lead counts, then every part above it with {@code axis},
     * capped at {@code max} ({@code maxMastHeight + 1}), so at most {@code max - 1} cells above the lead are read.
     */
    public static int height(IntFunction<Cell> cellAt, IntFunction<Heading.Axis> axisAt, Heading.Axis axis, int max) {
        int height = 1;
        while (height < max && cellAt.apply(height) == Cell.PART && axisAt.apply(height) == axis)
            height++;
        return height;
    }

    /**
     * Whether there is a rail under a lead part: walking down from {@code cellBelow(1)} (the cell directly below the
     * lead) through air and door parts, at most {@code max} cells, the first other cell is a sill or an open rail (a
     * dock counts as a rail). Without any rail below the stack stays closed (design §5.1); the walk through air keeps
     * the upper piece of a split stack opening for the crane whose mast passes through it.
     */
    public static boolean railBelow(IntFunction<Cell> cellBelow, int max) {
        for (int distance = 1; distance <= max; distance++) {
            Cell cell = cellBelow.apply(distance);
            if (cell == Cell.AIR || cell == Cell.PART)
                continue;
            return cell == Cell.SILL || cell == Cell.RAIL;
        }
        return false;
    }

    /**
     * Every stack in the cells {@code 0 .. size - 1} of a column, bottom up ({@code cellAt(-1)} is the cell below the
     * column), by the lead rule for columns of any height. Each lead's height is {@link #height} capped at
     * {@code max}.
     */
    public static List<Column> columns(IntFunction<Cell> cellAt, IntFunction<Heading.Axis> axisAt, int size, int max) {
        List<Column> columns = new ArrayList<>();
        int[] heights = new int[size]; // 0 for a cell that does not lead
        int[] runs = new int[size]; // carried up from the cell below, as the block entity does
        for (int index = 0; index < size; index++) {
            Cell own = cellAt.apply(index);
            Cell below = cellAt.apply(index - 1);
            int at = index;
            int run = index == 0
                    ? runBelow(distance -> cellAt.apply(at - distance), distance -> axisAt.apply(at - distance),
                            axisAt.apply(index), max)
                    : carriedRun(below, isDoor(below) ? axisAt.apply(index - 1) : null, axisAt.apply(index),
                            runs[index - 1], max);
            runs[index] = run;
            if (!isLead(own, below, isDoor(below) ? axisAt.apply(index - 1) : null, axisAt.apply(index), run,
                    () -> at - max >= 0 && heights[at - max] == max, max))
                continue;
            heights[index] = height(offset -> cellAt.apply(at + offset), offset -> axisAt.apply(at + offset),
                    axisAt.apply(at), max);
            columns.add(new Column(at, heights[index], below));
        }
        return columns;
    }
}
