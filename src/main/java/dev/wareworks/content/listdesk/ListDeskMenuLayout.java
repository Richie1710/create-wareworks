package dev.wareworks.content.listdesk;

import java.util.Objects;

import dev.wareworks.content.station.StockKeeperMenuLayout;
import dev.wareworks.core.listdesk.ListDeskLimits;

/**
 * Where everything sits in a List Desk's window (issue #59, spec §5.2), in window coordinates (add {@code leftPos} and
 * {@code topPos} for the screen). Shared by both sides, because {@code Slot#x} and {@code Slot#y} are final, and free
 * of client classes.
 * <p>
 * <b>The grid</b> has {@value #COLUMNS} columns, one grid row being one clipboard page, and shows
 * {@value #VISIBLE_ROWS} rows at once. The page numbers stand in a zone left of it, which is also where the wheel
 * scrolls ({@link #pageLabels()}, beside the scroll bar), so the wheel over a cell can change its amount. Right of the
 * grid: the clipboard slot and below it the Load, Write and Clear buttons. Below the grid: the detail line of the
 * selected cell (its name, the amount field inside it, the stacks), the status line (two text lines) and the player
 * inventory.
 * <p>
 * <b>Size budget.</b> The window is {@value #WIDTH} wide like the stock keeper's and at most {@value #MAX_HEIGHT}
 * high, the height vanilla keeps at every GUI scale.
 */
public final class ListDeskMenuLayout {
    /** Window width: the stock keeper's. */
    public static final int WIDTH = StockKeeperMenuLayout.WIDTH;
    /** Free space left and right. */
    public static final int MARGIN = 7;
    /** Edge length of a cell and of a slot. */
    public static final int SLOT = 18;
    /** Cells per grid row: the entries of one clipboard page. */
    public static final int COLUMNS = ListDeskLimits.ENTRIES_PER_PAGE;
    /** Grid rows shown at once. */
    public static final int VISIBLE_ROWS = 5;
    /** Tallest window that fits at every GUI scale. */
    public static final int MAX_HEIGHT = 240;
    /** Client ticks a button stays armed for its confirming second click. */
    public static final int ARM_TICKS = 60;
    /** Digits the amount field takes (1 000 000 has seven). */
    public static final int AMOUNT_DIGITS = 7;

    /** Height of the title row above the grid. */
    public static final int TITLE_HEIGHT = 14;
    /** Width of the page number zone left of the grid ("19" and a little room). */
    public static final int PAGE_LABEL_WIDTH = 14;
    /** Width of the scroll bar right of the grid. */
    public static final int SCROLL_WIDTH = 6;
    /** Space between neighbouring parts. */
    public static final int GAP = 2;
    /** Height of a button. */
    public static final int BUTTON_HEIGHT = 16;
    /** Space between two buttons. */
    public static final int BUTTON_GAP = 3;
    /** Height of the detail line: a slot, so the field and an icon fit. */
    public static final int DETAIL_HEIGHT = SLOT;
    /** Width of the amount field: seven digits and its padding. */
    public static final int AMOUNT_WIDTH = AMOUNT_DIGITS * 6 + 8;
    /** Height of the amount field. */
    public static final int AMOUNT_HEIGHT = 12;
    /** Left edge of the amount field, from the detail line's left edge: the item name stands before it. */
    public static final int AMOUNT_OFFSET = 76;
    /** Height of one text line. */
    public static final int TEXT_LINE = 10;
    /** Height of the status line: two text lines. */
    public static final int STATUS_HEIGHT = 2 * TEXT_LINE;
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

    private static final int GRID_X = MARGIN + PAGE_LABEL_WIDTH + 1;
    private static final int GRID_Y = TITLE_HEIGHT;
    private static final int GRID_WIDTH = COLUMNS * SLOT;
    private static final int GRID_HEIGHT = VISIBLE_ROWS * SLOT;
    private static final int SCROLL_X = GRID_X + GRID_WIDTH + 1;
    private static final int SIDE_X = SCROLL_X + SCROLL_WIDTH + GAP;
    private static final int SIDE_WIDTH = WIDTH - MARGIN - SIDE_X;
    private static final int INNER_WIDTH = WIDTH - 2 * MARGIN;
    private static final int DETAIL_Y = GRID_Y + GRID_HEIGHT + GAP;
    private static final int STATUS_Y = DETAIL_Y + DETAIL_HEIGHT + 1;
    private static final int PLAYER_LABEL_Y = STATUS_Y + STATUS_HEIGHT + 1;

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
    }

    /** Grid rows {@code entries} entries take, the "+" cell counted while fewer than 128: at least 1. */
    public static int gridRows(int entries) {
        int cells = Math.min(Math.max(0, entries) + 1, ListDeskLimits.MAX_ENTRIES);
        return Math.max(1, (cells + COLUMNS - 1) / COLUMNS);
    }

    /** The largest scroll offset in grid rows for {@code entries} entries. */
    public static int maxScroll(int entries) {
        return Math.max(0, gridRows(entries) - VISIBLE_ROWS);
    }

    /** The cell in visible row {@code visibleRow} ({@code 0 .. VISIBLE_ROWS - 1}) and column {@code column}. */
    public Box cell(int visibleRow, int column) {
        int row = Math.max(0, Math.min(visibleRow, VISIBLE_ROWS - 1));
        int col = Math.max(0, Math.min(column, COLUMNS - 1));
        return new Box(GRID_X + col * SLOT, GRID_Y + row * SLOT, SLOT, SLOT);
    }

    /** The zone left of the grid with the page numbers; the wheel scrolls there. */
    public Box pageLabels() {
        return new Box(MARGIN, GRID_Y, PAGE_LABEL_WIDTH, GRID_HEIGHT);
    }

    /** The scroll bar right of the grid; the wheel scrolls there too. */
    public Box scrollBar() {
        return new Box(SCROLL_X, GRID_Y, SCROLL_WIDTH, GRID_HEIGHT);
    }

    /** The clipboard slot's cell; the slot's item sits one pixel inside it. */
    public Box clipboardSlot() {
        return new Box(SIDE_X + (SIDE_WIDTH - SLOT) / 2, GRID_Y, SLOT, SLOT);
    }

    /** One of the three buttons, below the clipboard slot. */
    public Box button(ListDeskButton button) {
        Objects.requireNonNull(button, "button");
        int top = GRID_Y + SLOT + 2 * GAP + button.ordinal() * (BUTTON_HEIGHT + BUTTON_GAP);
        return new Box(SIDE_X, top, SIDE_WIDTH, BUTTON_HEIGHT);
    }

    /** The detail line of the selected cell; the amount field lies inside it. */
    public Box detailLine() {
        return new Box(MARGIN, DETAIL_Y, INNER_WIDTH, DETAIL_HEIGHT);
    }

    /** The amount field, inside the detail line. */
    public Box amountField() {
        return new Box(MARGIN + AMOUNT_OFFSET, DETAIL_Y + (DETAIL_HEIGHT - AMOUNT_HEIGHT) / 2, AMOUNT_WIDTH,
                AMOUNT_HEIGHT);
    }

    /** The status line: two text lines below the detail line. */
    public Box statusLine() {
        return new Box(MARGIN, STATUS_Y, INNER_WIDTH, STATUS_HEIGHT);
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

    /** Total window height. */
    public int height() {
        return playerSlotsY() + PLAYER_SLOTS_HEIGHT + BOTTOM_MARGIN;
    }
}
