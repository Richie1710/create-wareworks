package dev.wareworks.content.station;

import java.util.Objects;

/**
 * Where everything sits in a fluid filling station's window (ADR-095, the owner's mockup), in window coordinates (add
 * {@code leftPos} and {@code topPos} for the screen). Shared by both sides, because {@code Slot#x} and {@code Slot#y}
 * are final, and free of client classes.
 * <p>
 * <b>Left</b>, under the title: the search field and the grid of every fluid in stock, {@value #COLUMNS} cells to a row
 * and {@value #VISIBLE_ROWS} rows at once, with a narrow scroll bar right of it (the wheel scrolls over the grid and
 * the bar). <b>Right</b>, the panel: the selected fluid's name, then the input slot for empty containers, the nozzle
 * with the container under it and the output slot for filled ones. <b>Below</b>, across the whole inner width: the
 * reason line (two text lines, red while the station cannot be served) and the player inventory.
 * <p>
 * <b>Size budget.</b> The window is {@value #WIDTH} wide like the stock keeper's and {@link #height()} high, below the
 * {@value #MAX_HEIGHT} that every GUI scale keeps, so the window fits the 320x240 floor.
 */
public final class FluidFillingLayout {
    /** Window width: the stock keeper's. */
    public static final int WIDTH = StockKeeperMenuLayout.WIDTH;
    /** Tallest window that fits at every GUI scale. */
    public static final int MAX_HEIGHT = 240;
    /** Free space left and right. */
    public static final int MARGIN = 7;
    /** Edge length of a cell and of a slot. */
    public static final int SLOT = 18;
    /** Fluid cells per grid row. */
    public static final int COLUMNS = 5;
    /** Grid rows shown at once. */
    public static final int VISIBLE_ROWS = 4;
    /** Top of the title: the brass frame and two pixels. */
    public static final int TOP = 5;
    /** Height of one text line: the font's line height. */
    public static final int TEXT_LINE = 9;
    /** Height of the search field. */
    public static final int SEARCH_HEIGHT = 12;
    /** Width of the scroll bar right of the grid. */
    public static final int SCROLL_WIDTH = 4;
    /** Space between neighbouring parts. */
    public static final int GAP = 2;
    /** Width of the nozzle picture between the two slots. */
    public static final int NOZZLE_WIDTH = 28;
    /** Height of the nozzle picture: the spout above and the container under it. */
    public static final int NOZZLE_HEIGHT = 36;
    /** Height of the reason line: two text lines. */
    public static final int REASON_HEIGHT = 2 * TEXT_LINE;
    /** Height of the player inventory's label. */
    public static final int LABEL_HEIGHT = 10;
    /** Slots per row of the player inventory. */
    public static final int PLAYER_COLUMNS = 9;
    /** {@code MenuBase#addPlayerSlots} puts the hotbar this far below the first inventory row. */
    public static final int HOTBAR_OFFSET = 58;
    /** Height of the player inventory block. */
    public static final int PLAYER_SLOTS_HEIGHT = HOTBAR_OFFSET + SLOT;
    /** Free space below the last slot row. */
    public static final int BOTTOM_MARGIN = 5;
    /** No cell under a point. */
    public static final int NO_CELL = -1;

    private static final int TITLE_Y = TOP;
    private static final int SEARCH_Y = TITLE_Y + TEXT_LINE + GAP;
    private static final int GRID_X = MARGIN;
    private static final int GRID_Y = SEARCH_Y + SEARCH_HEIGHT + GAP;
    private static final int GRID_WIDTH = COLUMNS * SLOT;
    private static final int GRID_HEIGHT = VISIBLE_ROWS * SLOT;
    private static final int SCROLL_X = GRID_X + GRID_WIDTH + 1;
    private static final int PANEL_X = SCROLL_X + SCROLL_WIDTH + 2 * GAP;
    private static final int PANEL_WIDTH = WIDTH - MARGIN - PANEL_X;
    private static final int SELECTED_Y = SEARCH_Y;
    private static final int PARTS_WIDTH = SLOT + GAP + NOZZLE_WIDTH + GAP + SLOT;
    private static final int PARTS_X = PANEL_X + (PANEL_WIDTH - PARTS_WIDTH) / 2;
    private static final int NOZZLE_Y = GRID_Y + (GRID_HEIGHT - NOZZLE_HEIGHT) / 2;
    private static final int SLOT_Y = NOZZLE_Y + NOZZLE_HEIGHT - SLOT;
    private static final int REASON_Y = GRID_Y + GRID_HEIGHT + GAP;
    private static final int PLAYER_LABEL_Y = REASON_Y + REASON_HEIGHT + 1;

    /**
     * A rectangle in window coordinates.
     *
     * @param x      left edge
     * @param y      top edge
     * @param width  width, at least 0
     * @param height height, at least 0
     */
    public record Box(int x, int y, int width, int height) {
        public Box {
            width = Math.max(0, width);
            height = Math.max(0, height);
        }

        /** Whether the point lies inside, left and top edges included, right and bottom excluded. */
        public boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }

        /** Whether the two rectangles share any point. */
        public boolean overlaps(Box other) {
            Objects.requireNonNull(other, "other");
            return x < other.x + other.width && other.x < x + width && y < other.y + other.height
                    && other.y < y + height;
        }

        /** This rectangle moved by {@code dx}, {@code dy}. */
        public Box offset(int dx, int dy) {
            return new Box(x + dx, y + dy, width, height);
        }
    }

    /** Grid rows {@code entries} fluids take: at least 1. */
    public static int gridRows(int entries) {
        return Math.max(1, (Math.max(0, entries) + COLUMNS - 1) / COLUMNS);
    }

    /** The largest scroll offset in grid rows for {@code entries} fluids. */
    public static int maxScroll(int entries) {
        return Math.max(0, gridRows(entries) - VISIBLE_ROWS);
    }

    /** {@code scroll} clamped to {@code 0 .. maxScroll(entries)}. */
    public static int clampScroll(int scroll, int entries) {
        return Math.max(0, Math.min(scroll, maxScroll(entries)));
    }

    /** The cell in visible row {@code visibleRow} and column {@code column}, both clamped into the grid. */
    public Box cell(int visibleRow, int column) {
        int row = Math.max(0, Math.min(visibleRow, VISIBLE_ROWS - 1));
        int col = Math.max(0, Math.min(column, COLUMNS - 1));
        return new Box(GRID_X + col * SLOT, GRID_Y + row * SLOT, SLOT, SLOT);
    }

    /**
     * The index of the fluid whose cell lies under window point ({@code x}, {@code y}) with the grid scrolled down by
     * {@code scroll} rows, or {@link #NO_CELL} when the point is outside the grid or on a cell with no fluid.
     */
    public int cellAt(double x, double y, int scroll, int entries) {
        if (!grid().contains(x, y))
            return NO_CELL;
        int column = (int) Math.floor((x - GRID_X) / SLOT);
        int row = (int) Math.floor((y - GRID_Y) / SLOT);
        int index = (clampScroll(scroll, entries) + row) * COLUMNS + column;
        return index >= 0 && index < entries ? index : NO_CELL;
    }

    /**
     * The window area of fluid {@code index}'s cell with the grid scrolled down by {@code scroll} rows, or {@code null}
     * when that cell is not shown.
     */
    public Box cellOf(int index, int scroll, int entries) {
        if (index < 0 || index >= entries)
            return null;
        int row = index / COLUMNS - clampScroll(scroll, entries);
        if (row < 0 || row >= VISIBLE_ROWS)
            return null;
        return cell(row, index % COLUMNS);
    }

    /** The whole grid. */
    public Box grid() {
        return new Box(GRID_X, GRID_Y, GRID_WIDTH, GRID_HEIGHT);
    }

    /** The scroll bar right of the grid. */
    public Box scrollBar() {
        return new Box(SCROLL_X, GRID_Y, SCROLL_WIDTH, GRID_HEIGHT);
    }

    /** The window's title, above the search field. */
    public Box title() {
        return new Box(MARGIN, TITLE_Y, WIDTH - 2 * MARGIN, TEXT_LINE);
    }

    /** The search field above the grid, as wide as the grid and its scroll bar. */
    public Box searchField() {
        return new Box(GRID_X, SEARCH_Y, GRID_WIDTH + 1 + SCROLL_WIDTH, SEARCH_HEIGHT);
    }

    /** The right-hand panel: the selected fluid, the slots and the nozzle. */
    public Box panel() {
        return new Box(PANEL_X, SEARCH_Y, PANEL_WIDTH, GRID_Y + GRID_HEIGHT - SEARCH_Y);
    }

    /** The selected fluid's name, at the top of the panel. */
    public Box selectedLine() {
        return new Box(PANEL_X, SELECTED_Y, PANEL_WIDTH, TEXT_LINE);
    }

    /** The input slot's cell; the slot's item sits one pixel inside it. */
    public Box inputSlot() {
        return new Box(PARTS_X, SLOT_Y, SLOT, SLOT);
    }

    /** The nozzle picture between the two slots: the spout and the container standing under it. */
    public Box nozzle() {
        return new Box(PARTS_X + SLOT + GAP, NOZZLE_Y, NOZZLE_WIDTH, NOZZLE_HEIGHT);
    }

    /** The output slot's cell; the slot's item sits one pixel inside it. */
    public Box outputSlot() {
        return new Box(PARTS_X + SLOT + GAP + NOZZLE_WIDTH + GAP, SLOT_Y, SLOT, SLOT);
    }

    /** The reason line: two text lines under the grid and the panel. */
    public Box reasonLine() {
        return new Box(MARGIN, REASON_Y, WIDTH - 2 * MARGIN, REASON_HEIGHT);
    }

    /** Top of the player inventory's label. */
    public int playerLabelY() {
        return PLAYER_LABEL_Y;
    }

    /** Left edge of the player inventory's first slot item. */
    public int playerSlotsX() {
        return (WIDTH - PLAYER_COLUMNS * SLOT) / 2;
    }

    /** Top edge of the player inventory's first slot item. */
    public int playerSlotsY() {
        return PLAYER_LABEL_Y + LABEL_HEIGHT;
    }

    /** The player inventory block: three rows and the hotbar. */
    public Box playerSlots() {
        return new Box(playerSlotsX() - 1, playerSlotsY() - 1, PLAYER_COLUMNS * SLOT, PLAYER_SLOTS_HEIGHT);
    }

    /** Total window height. */
    public int height() {
        return playerSlotsY() + PLAYER_SLOTS_HEIGHT + BOTTOM_MARGIN;
    }
}
