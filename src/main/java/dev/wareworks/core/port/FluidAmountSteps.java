package dev.wareworks.core.port;

/**
 * The amount board of a fluid output (issue #77, ADR-094): how a cell of Create's value settings board maps to the
 * millibuckets one redstone pulse orders, and back.
 * <p>
 * Create 6.0.10 sets a value on a board of rows and columns rather than with the mouse wheel. The board has three rows
 * of {@link #MAX_COLUMN} columns each, with a milestone every {@link #MILESTONE} columns: row 0 counts single
 * millibuckets (1 to 40), row 1 steps of 25 (25 to 1000) and row 2 steps of 100 (100 to 4000). The default of one
 * bucket is row 2, column 10.
 */
public final class FluidAmountSteps {
    /** The last column of every row. */
    public static final int MAX_COLUMN = 40;
    /** A milestone every this many columns. */
    public static final int MILESTONE = 10;
    /** The millibuckets one column is worth, per row. */
    public static final int[] ROW_MULTIPLIERS = {1, 25, 100};
    /** The default amount per pulse: one bucket. */
    public static final int DEFAULT_MB = 1000;
    /** The smallest amount per pulse. */
    public static final int MIN_MB = 1;
    /** The largest amount per pulse: one crane tank. */
    public static final int MAX_MB = 4000;

    private FluidAmountSteps() {
    }

    /**
     * The millibuckets of a board cell: column times the row's multiplier. Column 0 counts as 1, an unknown row as row
     * 0, and the result is clamped to {@link #MIN_MB}..{@link #MAX_MB}.
     */
    public static int mbOf(int row, int column) {
        int r = row < 0 || row >= ROW_MULTIPLIERS.length ? 0 : row;
        long mb = (long) Math.max(1, column) * ROW_MULTIPLIERS[r];
        return clamp(mb);
    }

    /**
     * The board cell {@code {row, column}} that shows {@code mb}: row 2 for whole hundreds, row 1 for multiples of 25,
     * otherwise row 0 with the column clamped to {@link #MAX_COLUMN}. The amount is clamped first.
     */
    public static int[] settingsOf(int mb) {
        int value = clamp(mb);
        if (value % ROW_MULTIPLIERS[2] == 0)
            return new int[] {2, value / ROW_MULTIPLIERS[2]};
        if (value % ROW_MULTIPLIERS[1] == 0)
            return new int[] {1, value / ROW_MULTIPLIERS[1]};
        return new int[] {0, Math.min(MAX_COLUMN, value)};
    }

    /** {@code mb} clamped to {@link #MIN_MB}..{@link #MAX_MB}. */
    public static int clamp(long mb) {
        return (int) Math.max(MIN_MB, Math.min(MAX_MB, mb));
    }
}
