package dev.wareworks.dev;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.content.schematics.cannon.SchematicannonScreen;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;
import com.simibubi.create.foundation.gui.widget.IconButton;
import com.simibubi.create.foundation.gui.widget.ScrollInput;

import dev.wareworks.client.gui.FluidFillingScreen;
import dev.wareworks.client.gui.ListDeskScreen;
import dev.wareworks.client.gui.TerminalCraftPanel;
import dev.wareworks.client.gui.TerminalListTable;
import dev.wareworks.client.gui.WarehouseOptimizerScreen;
import dev.wareworks.client.gui.WarehouseProductionScreen;
import dev.wareworks.client.gui.WarehouseStockKeeperScreen;
import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskButton;
import dev.wareworks.content.station.ProductionMenuLayout;
import dev.wareworks.content.station.StockKeeperMenuLayout;
import dev.wareworks.content.station.TerminalMenuLayout;
import dev.wareworks.core.crafting.CraftFetchQuestion;
import dev.wareworks.core.terminal.RequestConfirmation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.phys.Vec2;

/**
 * Mouse and key input into an open screen, delivered through the methods GLFW's input callbacks call: a click is
 * {@code MouseHandler#onPress} with a press and then a release, a scroll is {@code MouseHandler#onScroll}, a key is
 * {@code KeyboardHandler#keyPress}. So everything between the device and the screen runs as for a person (NeoForge's
 * screen input events, {@code Screen#afterMouseAction}, the GUI scale conversion, the screen's own hit testing); only the
 * GLFW event itself is missing. The mouse position is written into the mouse handler right before, in the same client
 * thread task; the real mouse and keyboard do not reach the handlers at all, because the harness has replaced the
 * window's input callbacks ({@code VisualTestHarness#lockInput}). No input is ever sent while no screen is open
 * (the mouse handler would grab the mouse then).
 * <p>
 * <b>No modifier key is ever held, and none can be.</b> {@code Screen#hasShiftDown} and {@code hasControlDown} poll
 * GLFW's key state rather than reading the modifiers of the click event, so only a physical key can set one — which is
 * why {@link #click} instead <i>fails</i> when it finds one held ({@link #requireNoModifiers}) and why a scenario that
 * needs a modified click calls the branch the screen takes for it and says so.
 * <p>
 * The helpers that find where something is drawn read the screens' private layouts by reflection and check the result
 * against the screens' own hit tests before anything is clicked. Dev tooling only (ADR-014).
 */
final class ScreenInput {
    private static final Field MOUSE_X = field(MouseHandler.class, "xpos");
    private static final Field MOUSE_Y = field(MouseHandler.class, "ypos");
    private static final Method ON_PRESS = method(MouseHandler.class, "onPress", long.class, int.class, int.class,
            int.class);
    private static final Method ON_SCROLL = method(MouseHandler.class, "onScroll", long.class, double.class,
            double.class);
    private static final Field TERMINAL_LAYOUT = field(WarehouseTerminalScreen.class, "layout");
    private static final Field TERMINAL_AMOUNT = field(WarehouseTerminalScreen.class, "amountInput");
    private static final Field TERMINAL_SORT_BUTTON = field(WarehouseTerminalScreen.class, "sortButton");
    /** An icon button's own icon, so a run can tell three orders apart by what the button draws. */
    private static final Field BUTTON_ICON = field(IconButton.class, "icon");
    private static final Field TERMINAL_LIST_BUTTON = field(WarehouseTerminalScreen.class, "listButton");
    /** The button that chooses where a click delivers: here or a package door (M27, issue #18). */
    private static final Field TERMINAL_DOOR_BUTTON = field(WarehouseTerminalScreen.class, "doorButton");
    private static final Method TERMINAL_CELL_AT = method(WarehouseTerminalScreen.class, "cellAt", double.class,
            double.class);
    private static final Method TERMINAL_ORDER_AT = method(WarehouseTerminalScreen.class, "orderAt", double.class,
            double.class);
    private static final Method TERMINAL_CANCEL_MARK_X = method(WarehouseTerminalScreen.class, "cancelMarkX");
    private static final Method TERMINAL_CONFIRM_LINES = method(WarehouseTerminalScreen.class, "confirmationLines",
            RequestConfirmation.class);
    /** The toggle that folds the crafting panel out and in, and the panel's Clear button (M32, issue #24). */
    private static final Field TERMINAL_CRAFT_TOGGLE = field(WarehouseTerminalScreen.class, "craftToggle");
    private static final Field TERMINAL_CRAFT_CLEAR = field(WarehouseTerminalScreen.class, "craftClear");
    /** The craft order's button: Fetch, Answer, Resume or Cancel (issue #24, slice 2). */
    private static final Field TERMINAL_CRAFT_FETCH = field(WarehouseTerminalScreen.class, "craftFetch");
    /** The lines of the Fetch question the confirmation panel draws (issue #24, slice 2). */
    private static final Method TERMINAL_CRAFT_CONFIRM_LINES = method(WarehouseTerminalScreen.class,
            "craftFetchConfirmationLines", CraftFetchQuestion.class);
    private static final Field PRODUCTION_LAYOUT = field(WarehouseProductionScreen.class, "layout");
    private static final Method PRODUCTION_CELL_AT = method(WarehouseProductionScreen.class, "cellAt", double.class,
            double.class);
    private static final Method PRODUCTION_OVER_STOPPED = method(WarehouseProductionScreen.class, "isOverStoppedRow",
            double.class, double.class);
    private static final Method PRODUCTION_TOOLTIP_AT = method(WarehouseProductionScreen.class, "tooltipAt", int.class,
            int.class);
    /**
     * The arrow of the production screen, for the Crafter Feeder's red patterns (issue #34). Its tab hit test is public
     * since the tab strip scrolls (issue #35), so it needs no handle.
     */
    private static final Method PRODUCTION_OVER_ARROW = method(WarehouseProductionScreen.class, "isOverArrow",
            double.class, double.class);
    private static final Method KEEPER_ROW_AT = method(WarehouseStockKeeperScreen.class, "rowAt", double.class,
            double.class);
    private static final Method KEEPER_FIELD_AT = method(WarehouseStockKeeperScreen.class, "numberFieldAt",
            double.class, int.class);
    private static final Method KEEPER_OVER_STATUS = method(WarehouseStockKeeperScreen.class, "isOverStatus",
            double.class, double.class, int.class);
    private static final Method KEEPER_OVER_UNIT = method(WarehouseStockKeeperScreen.class, "isOverUnit",
            double.class, double.class, int.class);
    private static final Method KEEPER_TOOLTIP_AT = method(WarehouseStockKeeperScreen.class, "tooltipAt", int.class,
            int.class);
    private static final Method KEEPER_OVER_CELL = method(WarehouseStockKeeperScreen.class, "isOverCell",
            double.class, double.class, int.class);
    /** The Warehouse Optimizer's hit tests, its tooltip, its status line and its Optimise button (issue #46). */
    private static final Method OPTIMIZER_ROW_AT = method(WarehouseOptimizerScreen.class, "rowAt", double.class,
            double.class);
    private static final Method OPTIMIZER_OVER_CELL = method(WarehouseOptimizerScreen.class, "isOverCell",
            double.class, double.class, int.class);
    private static final Method OPTIMIZER_OVER_STATUS = method(WarehouseOptimizerScreen.class, "isOverStatus",
            double.class, double.class, int.class);
    private static final Method OPTIMIZER_OVER_LIST_CELL = method(WarehouseOptimizerScreen.class, "isOverListCell",
            double.class, double.class);
    private static final Method OPTIMIZER_OVER_CANCEL = method(WarehouseOptimizerScreen.class, "isOverCancel",
            double.class, double.class);
    private static final Method OPTIMIZER_TOOLTIP_AT = method(WarehouseOptimizerScreen.class, "tooltipAt", int.class,
            int.class);
    private static final Method OPTIMIZER_STATUS_LINE = method(WarehouseOptimizerScreen.class, "statusLine");
    private static final Field OPTIMIZER_BUTTON = field(WarehouseOptimizerScreen.class, "optimiseButton");
    private static final Field OPTIMIZER_MERGE_BUTTON = field(WarehouseOptimizerScreen.class, "mergeButton");
    private static final Method OPTIMIZER_OVER_PLACES = method(WarehouseOptimizerScreen.class, "isOverPlaces",
            double.class, double.class, int.class);
    /**
     * Create's Schematicannon screen (issue #45): the toggle that shows the placement settings, the "Skip missing
     * Blocks" option among them (built only once they are shown), and the Play and Stop buttons.
     */
    private static final Field CANNON_SETTINGS_BUTTON = field(SchematicannonScreen.class, "showSettingsButton");
    private static final Field CANNON_SKIP_MISSING_BUTTON = field(SchematicannonScreen.class, "skipMissingButton");
    private static final Field CANNON_PLAY_BUTTON = field(SchematicannonScreen.class, "playButton");
    private static final Field CANNON_STOP_BUTTON = field(SchematicannonScreen.class, "resetButton");
    /** What the optimizer screen's row hit test returns for "no row here" ({@code WarehouseOptimizerScreen.NONE}). */
    private static final int NO_OPTIMIZER_ROW = -1;
    /** What the keeper screen's own hit tests return for "nothing here" ({@code WarehouseStockKeeperScreen.NONE}). */
    private static final int NO_NUMBER_FIELD = -1;
    /** Middle of a vanilla 16x16 menu slot, measured from {@code Slot#x}/{@code y}. */
    private static final double SLOT_CENTRE = 8.0;
    /**
     * How far left of the progress row's right end the cancel mark's centre lies: the mark is one five pixel glyph
     * centred in the panel's eight pixel target ({@code TerminalCraftPanel#cancelAt} checks the point).
     */
    private static final double CANCEL_MARK_INSET = 4.0;
    private static final Method FIND_SLOT = method(AbstractContainerScreen.class, "findSlot", double.class,
            double.class);
    /**
     * The List Desk's tooltip, the lines of its status row, their colour and its amount field (issue #59): private to
     * the screen, read here so a run can check what a player reads before it is photographed.
     */
    private static final Method LIST_DESK_TOOLTIP_AT = method(ListDeskScreen.class, "tooltipAt", int.class,
            int.class);
    private static final Method LIST_DESK_STATUS_LINES = method(ListDeskScreen.class, "statusLines");
    private static final Method LIST_DESK_STATUS_COLOR = method(ListDeskScreen.class, "statusColor");
    private static final Field LIST_DESK_AMOUNT_FIELD = field(ListDeskScreen.class, "amountField");

    private ScreenInput() {
    }

    /** A point in GUI coordinates (the ones a screen's {@code mouseClicked} receives). */
    record Point(double x, double y) {
        @Override
        public String toString() {
            return String.format(java.util.Locale.ROOT, "(%.1f, %.1f)", x, y);
        }
    }

    // --- input ---------------------------------------------------------------------------------------------------

    /** A left click at {@code point}: press, then release. */
    static void click(Minecraft minecraft, Point point) {
        click(minecraft, point, GLFW.GLFW_MOUSE_BUTTON_LEFT);
    }

    /** A right click at {@code point}, which several screens read as "switch this off". */
    static void rightClick(Minecraft minecraft, Point point) {
        click(minecraft, point, GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    }

    /** A click with {@code button} at {@code point}: press, then release. */
    static void click(Minecraft minecraft, Point point, int button) {
        requireScreen(minecraft, "click");
        requireNoModifiers("click");
        moveMouse(minecraft, point);
        long window = minecraft.getWindow().getWindow();
        invoke(ON_PRESS, minecraft.mouseHandler, window, button, GLFW.GLFW_PRESS, 0);
        moveMouse(minecraft, point);
        invoke(ON_PRESS, minecraft.mouseHandler, window, button, GLFW.GLFW_RELEASE, 0);
    }

    /**
     * Puts the cursor on {@code point} without clicking, so the open screen draws what it draws for a player whose
     * mouse rests there — the tooltip of the cell under it, above all.
     */
    static void hover(Minecraft minecraft, Point point) {
        requireScreen(minecraft, "hover");
        moveMouse(minecraft, point);
    }

    /** One notch of the mouse wheel at {@code point}: positive scrolls up, negative down. */
    static void scroll(Minecraft minecraft, Point point, double notches) {
        requireScreen(minecraft, "scroll");
        moveMouse(minecraft, point);
        invoke(ON_SCROLL, minecraft.mouseHandler, minecraft.getWindow().getWindow(), 0.0, notches);
    }

    /** A key press and release, e.g. {@link GLFW#GLFW_KEY_ESCAPE}. */
    static void key(Minecraft minecraft, int key) {
        requireScreen(minecraft, "key");
        long window = minecraft.getWindow().getWindow();
        int scanCode = GLFW.glfwGetKeyScancode(key);
        minecraft.keyboardHandler.keyPress(window, key, scanCode, GLFW.GLFW_PRESS, 0);
        minecraft.keyboardHandler.keyPress(window, key, scanCode, GLFW.GLFW_RELEASE, 0);
    }

    /**
     * Lets go of the use key's mouse button at {@code point}: {@code MouseHandler#onPress} with a release only, so the open
     * screen's {@code mouseReleased} runs as for a player who lets go. That is how Create's value board
     * ({@link ValueSettingsScreen}, opened by holding use on a value box) takes the cell under the cursor; the press that
     * opened it happened in the world, and opening a screen released the key mapping, so no press is sent here.
     */
    static void releaseUse(Minecraft minecraft, Point point) {
        requireScreen(minecraft, "release of the use button");
        requireNoModifiers("release of the use button");
        InputConstants.Key use = minecraft.options.keyUse.getKey();
        if (use.getType() != InputConstants.Type.MOUSE)
            throw new VisualTestException("the use key is bound to " + use + ", not to a mouse button");
        moveMouse(minecraft, point);
        invoke(ON_PRESS, minecraft.mouseHandler, minecraft.getWindow().getWindow(), use.getValue(), GLFW.GLFW_RELEASE,
                0);
    }

    /** Writes the cursor position the mouse handler converts back to {@code point} (window pixels from GUI units). */
    private static void moveMouse(Minecraft minecraft, Point point) {
        double toWindowX = (double) minecraft.getWindow().getScreenWidth() / minecraft.getWindow().getGuiScaledWidth();
        double toWindowY = (double) minecraft.getWindow().getScreenHeight() / minecraft.getWindow().getGuiScaledHeight();
        set(MOUSE_X, minecraft.mouseHandler, point.x() * toWindowX);
        set(MOUSE_Y, minecraft.mouseHandler, point.y() * toWindowY);
    }

    private static void requireScreen(Minecraft minecraft, String what) {
        if (minecraft.screen == null)
            throw new VisualTestException("no screen is open for the " + what);
    }

    /**
     * Fails while a modifier key is physically held down.
     * <p>
     * {@code Screen#hasShiftDown} and {@code hasControlDown} poll GLFW's key state rather than reading the modifiers of
     * the click event, so a screen reads the <b>real</b> keyboard of whoever is at the machine — and every screen this
     * class clicks means something different with Shift or Ctrl held (a terminal asks for a stack or for everything, a
     * stock keeper writes an item into a row, a production screen scrolls in coarse steps). A run in which somebody
     * happens to rest a hand on Shift would therefore assert something other than what its step says, which has to be a
     * loud failure rather than a silently different result. It is also the reason no method here can <i>hold</i> a
     * modifier: nothing but a physical key can make GLFW report one.
     */
    static void requireNoModifiers(String what) {
        if (Screen.hasShiftDown() || Screen.hasControlDown() || Screen.hasAltDown())
            throw new VisualTestException("a modifier key is held down while the harness sends a " + what
                    + " (shift=" + Screen.hasShiftDown() + " ctrl=" + Screen.hasControlDown() + " alt="
                    + Screen.hasAltDown() + "); keep your hands off the keyboard while a visual test runs");
    }

    // --- where things are drawn ------------------------------------------------------------------------------------

    /** The centre of a widget. */
    static Point centre(AbstractWidget widget) {
        return new Point(widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0);
    }

    /**
     * The point of cell ({@code row}, {@code column}) on Create's value board, from the board's own
     * {@code getCoordinateOfValue}, checked with its own {@code getClosestCoordinate} (which a release there reads).
     */
    static Point valueBoardCell(ValueSettingsScreen screen, int row, int column) {
        requireNoModifiers("value board lookup");
        Vec2 coordinate = screen.getCoordinateOfValue(row, column);
        Point point = new Point(coordinate.x, coordinate.y);
        ValueSettings closest = screen.getClosestCoordinate((int) point.x(), (int) point.y());
        if (closest.row() != row || closest.value() != column)
            throw new VisualTestException("the value board's cell (" + row + ", " + column + ") is drawn at " + point
                    + ", but the board reads (" + closest.row() + ", " + closest.value() + ") there");
        return point;
    }

    /** The terminal's amount scroll input. */
    static ScrollInput terminalAmount(WarehouseTerminalScreen screen) {
        return (ScrollInput) get(TERMINAL_AMOUNT, screen);
    }

    /**
     * The centre of the cell of item {@code index} of the terminal's visible stock grid ({@code visibleEntries()}),
     * checked with the screen's own hit test. Since M31 the fluid cells form a block above the items, so the item's grid
     * cell is {@code itemCellOffset() + index}.
     */
    static Point terminalCell(WarehouseTerminalScreen screen, int index) {
        return terminalGridCell(screen, screen.itemCellOffset() + index);
    }

    /**
     * The centre of fluid cell {@code index} of the terminal's visible fluid block ({@code visibleFluids()}, M31),
     * checked with the screen's own hit test.
     */
    static Point terminalFluidCell(WarehouseTerminalScreen screen, int index) {
        if (index < 0 || index >= screen.visibleFluids().size())
            throw new VisualTestException("the terminal shows no fluid cell " + index + " (it shows "
                    + screen.visibleFluids().size() + ")");
        return terminalGridCell(screen, index);
    }

    /** The centre of grid cell {@code index} of the terminal, checked with the screen's own hit test. */
    private static Point terminalGridCell(WarehouseTerminalScreen screen, int index) {
        TerminalMenuLayout layout = (TerminalMenuLayout) get(TERMINAL_LAYOUT, screen);
        int column = index % TerminalMenuLayout.GRID_COLUMNS;
        int row = index / TerminalMenuLayout.GRID_COLUMNS;
        Point point = new Point(screen.getGuiLeft() + layout.gridX() + column * TerminalMenuLayout.SLOT
                + TerminalMenuLayout.SLOT / 2.0, screen.getGuiTop() + layout.gridY() + row * TerminalMenuLayout.SLOT
                + TerminalMenuLayout.SLOT / 2.0);
        int hit = (Integer) invoke(TERMINAL_CELL_AT, screen, point.x(), point.y());
        if (hit != index)
            throw new VisualTestException("the terminal's hit test puts " + point + " on cell " + hit + ", not " + index);
        return point;
    }

    /**
     * The centre of one of the two buttons of the terminal's confirmation panel (M15 part 2), checked with the
     * screen's own hit test.
     * <p>
     * The panel is the same one for both of the terminal's questions since M23 (issue #19) — a click's cost and a
     * whole clipboard list's — so this asks the screen whether it is asking <i>anything</i>
     * ({@code WarehouseTerminalScreen#isAskingSomething}) rather than only about a click's question.
     *
     * @param confirm {@code true} for "Confirm", {@code false} for "Cancel"
     */
    static Point terminalConfirmButton(WarehouseTerminalScreen screen, boolean confirm) {
        if (!screen.isAskingSomething())
            throw new VisualTestException("the terminal is not asking anything, so it draws no confirm button");
        // The screen hands out the centre itself: its panel is laid out once per question and kept, so reflecting
        // three private helpers back together would be reading a geometry that no longer exists (M15 review fix).
        Point point = new Point(screen.confirmButtonCenterX(confirm), screen.confirmButtonCenterY());
        if (!screen.isOverConfirmButton(point.x(), point.y(), confirm))
            throw new VisualTestException("the terminal's hit test does not put " + point + " on the "
                    + (confirm ? "confirm" : "cancel") + " button");
        return point;
    }

    /**
     * The centre of the terminal's <b>list button</b> — the one button of a clipboard order (Fetch, Cancel, Resume or
     * Answer, M23, issue #19) — checked with the widget's own hit test.
     */
    static Point terminalListButton(WarehouseTerminalScreen screen) {
        return terminalButton(screen, TERMINAL_LIST_BUTTON, "list");
    }

    /**
     * The centre of the terminal's <b>sort button</b> — the one that cycles the three orders (M24, issue #17) —
     * checked with the widget's own hit test.
     */
    static Point terminalSortButton(WarehouseTerminalScreen screen) {
        return terminalButton(screen, TERMINAL_SORT_BUTTON, "sort");
    }

    /**
     * The centre of the terminal's <b>door button</b> — the one that chooses where a click delivers, here or a package
     * door (M27, issue #18) — checked with the widget's own hit test, which also fails while the button is hidden
     * because the warehouse has no door. The screen takes its clicks and its wheel itself
     * ({@code WarehouseTerminalScreen#mouseClicked}, {@code #mouseScrolled}), so input here runs a player's branch.
     */
    static Point terminalDoorButton(WarehouseTerminalScreen screen) {
        return terminalButton(screen, TERMINAL_DOOR_BUTTON, "door");
    }

    /** The centre of one of the terminal's icon buttons, checked with the widget's own hit test. */
    private static Point terminalButton(WarehouseTerminalScreen screen, Field field, String name) {
        return iconButton(screen, field, "terminal", name);
    }

    /** The centre of an icon button held in {@code field} of {@code screen}, checked with the widget's own hit test. */
    private static Point iconButton(Screen screen, Field field, String screenName, String name) {
        IconButton button = (IconButton) get(field, screen);
        if (button == null)
            throw new VisualTestException("the " + screenName + " screen has no " + name + " button yet (not laid out)");
        Point point = centre(button);
        if (!button.isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the " + name + " button's own hit test does not put " + point + " on it"
                    + (button.active ? "" : " (the button is inactive)"));
        return point;
    }

    // --- Create's Schematicannon screen (issue #45) ------------------------------------------------------------------

    /**
     * The centre of the Schematicannon's <b>placement settings</b> toggle, which shows and hides the row of options
     * "Skip missing Blocks" belongs to; checked with the widget's own hit test.
     */
    static Point cannonSettingsButton(SchematicannonScreen screen) {
        return iconButton(screen, CANNON_SETTINGS_BUTTON, "Schematicannon", "placement settings");
    }

    /**
     * The centre of the Schematicannon's <b>"Skip missing Blocks"</b> option, checked with the widget's own hit test.
     * The screen builds the button only while its placement settings are shown ({@link #cannonSettingsButton}), so
     * the field is read when the click is sent, never earlier.
     */
    static Point cannonSkipMissingButton(SchematicannonScreen screen) {
        return iconButton(screen, CANNON_SKIP_MISSING_BUTTON, "Schematicannon", "skip missing");
    }

    /** The centre of the Schematicannon's Play button; its hit test fails while the cannon already runs. */
    static Point cannonPlayButton(SchematicannonScreen screen) {
        return iconButton(screen, CANNON_PLAY_BUTTON, "Schematicannon", "play");
    }

    /** The centre of the Schematicannon's Stop button; its hit test fails while the cannon is stopped. */
    static Point cannonStopButton(SchematicannonScreen screen) {
        return iconButton(screen, CANNON_STOP_BUTTON, "Schematicannon", "stop");
    }

    // --- the terminal's crafting panel (M32, issue #24) --------------------------------------------------------------

    /**
     * The centre of the toggle that folds the terminal's crafting panel out and in, checked with the widget's own hit
     * test. The screen takes this click itself, before its widgets get theirs ({@code WarehouseTerminalScreen
     * #mouseClicked}), so a click here runs exactly the branch a player's does.
     */
    static Point terminalCraftToggle(WarehouseTerminalScreen screen) {
        return terminalButton(screen, TERMINAL_CRAFT_TOGGLE, "crafting toggle");
    }

    /** The lines the crafting toggle's tooltip draws, so a run can measure them in every language. */
    static List<Component> terminalCraftToggleTooltip(WarehouseTerminalScreen screen) {
        IconButton button = (IconButton) get(TERMINAL_CRAFT_TOGGLE, screen);
        if (button == null)
            throw new VisualTestException("the terminal screen has no crafting toggle yet (not laid out)");
        return List.copyOf(button.getToolTip());
    }

    /**
     * The centre of the crafting panel's Clear button, checked with the widget's own hit test. The button exists only
     * while the panel is folded out and is greyed out while the grid is empty, and a click on it then does nothing — so
     * both are failures here rather than a click that silently changes nothing.
     */
    static Point terminalCraftClear(WarehouseTerminalScreen screen) {
        IconButton button = (IconButton) get(TERMINAL_CRAFT_CLEAR, screen);
        if (button == null)
            throw new VisualTestException("the crafting panel is folded in, so it has no Clear button");
        if (!button.active)
            throw new VisualTestException("the crafting panel's Clear button is greyed out: the grid is empty");
        return terminalButton(screen, TERMINAL_CRAFT_CLEAR, "Clear");
    }

    /**
     * The centre of the crafting panel's order button — Fetch, or the Answer, Resume or Cancel it turns into while the
     * craft order is open — checked with the widget's own hit test and with the panel's, whose tooltip it shows. The
     * button exists only while the panel is folded out and is greyed out as Fetch while the grid is empty; both are
     * failures here rather than a click that silently does nothing.
     */
    static Point terminalCraftFetch(WarehouseTerminalScreen screen) {
        IconButton button = (IconButton) get(TERMINAL_CRAFT_FETCH, screen);
        if (button == null)
            throw new VisualTestException("the crafting panel is folded in, so it has no Fetch button");
        if (!button.active)
            throw new VisualTestException("the crafting panel's Fetch button is greyed out: the grid is empty");
        Point point = terminalButton(screen, TERMINAL_CRAFT_FETCH, "Fetch");
        if (!screen.craftPanel().fetchButtonAt(point.x(), point.y()))
            throw new VisualTestException("the crafting panel does not put the Fetch button's centre " + point
                    + " on its own Fetch place");
        return point;
    }

    /**
     * The centre of cell {@code cell} of the terminal's crafting grid, checked with the panel's own hit test — and
     * checked to be <b>nothing else</b>: neither a stock cell nor a menu slot claims the point, so a click there can
     * only ever be the panel's.
     */
    static Point terminalCraftCell(WarehouseTerminalScreen screen, int cell) {
        TerminalMenuLayout layout = (TerminalMenuLayout) get(TERMINAL_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.craftCellX(cell) + TerminalMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.craftCellY(cell) + TerminalMenuLayout.SLOT / 2.0);
        int hit = screen.craftPanel().cellAt(point.x(), point.y());
        if (hit != cell)
            throw new VisualTestException("the crafting panel's hit test puts " + point + " on cell " + hit + ", not "
                    + cell + (screen.isCraftPanelOpen() ? "" : " (the panel is folded in)"));
        requireOnlyCraftPanel(screen, point, "crafting cell " + cell);
        return point;
    }

    /** The centre of the crafting panel's result cell, checked with the panel's own hit test like a grid cell. */
    static Point terminalCraftResult(WarehouseTerminalScreen screen) {
        TerminalMenuLayout layout = (TerminalMenuLayout) get(TERMINAL_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.craftResultX() + TerminalMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.craftResultY() + TerminalMenuLayout.SLOT / 2.0);
        TerminalCraftPanel panel = screen.craftPanel();
        if (!panel.resultAt(point.x(), point.y()) || panel.cellAt(point.x(), point.y()) >= 0)
            throw new VisualTestException("the crafting panel's hit test does not put " + point + " on its result cell"
                    + (screen.isCraftPanelOpen() ? "" : " (the panel is folded in)"));
        requireOnlyCraftPanel(screen, point, "the crafting result");
        return point;
    }

    /**
     * A point on the cancel mark at the right end of the crafting panel's progress row, which gives the craft order up
     * (issue #24, slice 2), checked with the panel's own hit test — and checked to be nothing else: no grid cell, not
     * the result, no stock cell and no menu slot. The row is drawn only while the order is open, so a point the hit
     * test rejects is a failure rather than a click into the void.
     */
    static Point terminalCraftCancelMark(WarehouseTerminalScreen screen) {
        TerminalMenuLayout layout = (TerminalMenuLayout) get(TERMINAL_LAYOUT, screen);
        // Half the mark's glyph in from the row's right end, in the middle of the row's text line.
        Point point = new Point(screen.getGuiLeft() + TerminalMenuLayout.PANEL_CONTENT_X
                + TerminalMenuLayout.PANEL_CONTENT_WIDTH - CANCEL_MARK_INSET,
                screen.getGuiTop() + layout.craftProgressTextY() + TerminalMenuLayout.LABEL_HEIGHT / 2.0);
        TerminalCraftPanel panel = screen.craftPanel();
        if (!panel.cancelAt(point.x(), point.y()))
            throw new VisualTestException("the crafting panel's hit test does not put " + point + " on the progress "
                    + "row's cancel mark (order open: " + screen.craftOrderState().isOpen() + ", panel folded "
                    + (screen.isCraftPanelOpen() ? "out" : "in") + ")");
        if (panel.cellAt(point.x(), point.y()) >= 0 || panel.resultAt(point.x(), point.y())
                || panel.fetchButtonAt(point.x(), point.y()))
            throw new VisualTestException("the crafting panel puts the cancel mark's point " + point
                    + " on a grid cell, the result or the Fetch button as well");
        requireOnlyCraftPanel(screen, point, "the progress row's cancel mark");
        return point;
    }

    /**
     * Every line of the confirmation panel while the crafting panel's <b>Fetch question</b> is up (issue #24, slices 2
     * and 3), as it is drawn: the question with the crafts a Yes starts, the "changed" line of a repeated one, what
     * binds it — the buffer's room or the warehouse's stock — and what a Yes would have made first, with what the racks
     * alone could serve. The counterpart of {@link #terminalConfirmationLines} and
     * {@link #terminalListTable} for the third question the one panel shows.
     */
    static List<Component> terminalCraftConfirmationLines(WarehouseTerminalScreen screen) {
        CraftFetchQuestion<ItemKey> question = screen.craftConfirmation();
        if (question == null)
            throw new VisualTestException("the terminal is not asking about a Fetch, so it draws no Fetch question");
        @SuppressWarnings("unchecked")
        List<Component> lines = (List<Component>) invoke(TERMINAL_CRAFT_CONFIRM_LINES, screen, question);
        return lines;
    }

    /** Fails when a stock cell or a menu slot also claims {@code point}, which would make the click ambiguous. */
    private static void requireOnlyCraftPanel(WarehouseTerminalScreen screen, Point point, String what) {
        int stock = (Integer) invoke(TERMINAL_CELL_AT, screen, point.x(), point.y());
        if (stock >= 0)
            throw new VisualTestException("the terminal's stock grid claims " + point + " (cell " + stock
                    + ") as well as " + what);
        if (invoke(FIND_SLOT, screen, point.x(), point.y()) != null)
            throw new VisualTestException("a menu slot lies under " + what + " at " + point);
    }

    /** The icon the terminal's sort button currently draws, so a run can prove the three orders look different. */
    static Object terminalSortIcon(WarehouseTerminalScreen screen) {
        IconButton button = (IconButton) get(TERMINAL_SORT_BUTTON, screen);
        if (button == null)
            throw new VisualTestException("the terminal screen has no sort button yet (not laid out)");
        return get(BUTTON_ICON, button);
    }

    /**
     * The table the terminal's panel draws while a whole <b>clipboard list</b> is being asked about (issue #36), laid
     * out for the window as it is now: its rows exactly as drawn, its scroll row and where each row sits. A screenshot
     * cannot be trusted to prove which numbers a dialog names, so a run reads them.
     */
    static TerminalListTable terminalListTable(WarehouseTerminalScreen screen) {
        TerminalListTable table = screen.listTable();
        if (table == null)
            throw new VisualTestException("the terminal is not asking about a list, so it draws no list table");
        return table;
    }

    /** A point of the list table, as the table computed it for the window as it is now. */
    static Point terminalListPoint(TerminalListTable.Spot spot, String what) {
        if (spot == null)
            throw new VisualTestException("the list table does not show " + what + " right now");
        return new Point(spot.x(), spot.y());
    }

    /**
     * The centre of menu slot {@code index} of any container screen, checked with the screen's own slot lookup.
     * <p>
     * This is how an item is really carried from one slot to another: a left click picks the stack up onto the cursor
     * and a second one puts it down, which is what a player does when no shift-click is available
     * ({@link #requireNoModifiers}).
     */
    static Point menuSlot(AbstractContainerScreen<?> screen, int index) {
        List<Slot> slots = screen.getMenu().slots;
        if (index < 0 || index >= slots.size())
            throw new VisualTestException("the screen has no menu slot " + index + " (it has " + slots.size() + ")");
        Slot slot = slots.get(index);
        Point point = new Point(screen.getGuiLeft() + slot.x + SLOT_CENTRE, screen.getGuiTop() + slot.y + SLOT_CENTRE);
        if (invoke(FIND_SLOT, screen, point.x(), point.y()) != slot)
            throw new VisualTestException("the screen's slot lookup does not find menu slot " + index + " at " + point);
        return point;
    }

    /**
     * The centre of the <b>item half</b> of the visible production line {@code index} of the terminal, i.e. the part of a
     * chain's line that a click opens its step panel with (M20, issue #4), checked with the screen's own hit test.
     * <p>
     * A chain's line splits the click: the {@code x} column at its end gives up on the whole plan, everything left of it
     * asks for the steps ({@code WarehouseTerminalScreen#clickOrderLine}). This point is therefore also checked to lie a
     * whole margin left of the cancel mark, so a run can never take the one click for the other.
     */
    static Point terminalOrderLine(WarehouseTerminalScreen screen, int index) {
        TerminalMenuLayout layout = (TerminalMenuLayout) get(TERMINAL_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + TerminalMenuLayout.MARGIN + 1.0,
                screen.getGuiTop() + layout.orderLineY(index) + TerminalMenuLayout.LABEL_HEIGHT / 2.0);
        int hit = (Integer) invoke(TERMINAL_ORDER_AT, screen, point.x(), point.y());
        if (hit != index)
            throw new VisualTestException("the terminal's hit test puts " + point + " on order line " + hit + ", not "
                    + index);
        int cancelMarkX = (Integer) invoke(TERMINAL_CANCEL_MARK_X, screen);
        if (point.x() >= screen.getGuiLeft() + cancelMarkX - TerminalMenuLayout.MARGIN)
            throw new VisualTestException("the terminal draws its cancel mark at " + cancelMarkX + ", so " + point
                    + " would be read as giving up on the order instead of opening its steps");
        return point;
    }

    /**
     * The centre of one of the two buttons of the terminal's step panel (M20): "Give up on the chain" or "Close",
     * checked with the screen's own hit test.
     *
     * @param cancel {@code true} for the button that ends the whole plan, {@code false} for the one that only closes
     */
    static Point terminalStepButton(WarehouseTerminalScreen screen, boolean cancel) {
        if (screen.openStepPanelPlan().isEmpty())
            throw new VisualTestException("the terminal shows no step panel, so it draws no "
                    + (cancel ? "\"give up\"" : "\"close\"") + " button");
        // The screen hands out the centre itself, for the reason the confirmation panel's buttons do: its panel is laid
        // out once per order payload and kept, so reflecting the geometry back together would read a stale one.
        Point point = new Point(screen.stepButtonCenterX(cancel), screen.stepButtonCenterY());
        if (!screen.isOverStepButton(point.x(), point.y(), cancel))
            throw new VisualTestException("the terminal's hit test does not put " + point + " on the "
                    + (cancel ? "\"give up\"" : "\"close\"") + " button of the step panel");
        return point;
    }

    /**
     * The centre of the <b>stopped row</b> of a production station's screen — the safety stop's way back at the machine
     * that lost the batch (M20, issue #4) — checked with the screen's own hit test.
     * <p>
     * The row takes the first order line, and a station whose window has no order line at all draws it nowhere: the hit
     * test therefore answers whether a player could click it, and a point it rejects is a failure rather than a click
     * into the void.
     */
    static Point productionStoppedRow(WarehouseProductionScreen screen) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + ProductionMenuLayout.MARGIN + 1.0,
                screen.getGuiTop() + layout.orderLineY(0) + ProductionMenuLayout.LABEL_HEIGHT / 2.0);
        if (!(Boolean) invoke(PRODUCTION_OVER_STOPPED, screen, point.x(), point.y()))
            throw new VisualTestException("the production screen's hit test does not put " + point
                    + " on its stopped row (order lines: " + layout.orderLines() + ", stopped: "
                    + screen.state().stopped() + ")");
        return point;
    }

    /**
     * The tooltip a production station's screen draws for a mouse at {@code point} — the words of the stopped row or of
     * a pattern tab, which only exist while a cursor rests on them. The scenario hovers the point first, so the shot
     * shows what this reads.
     */
    static List<Component> productionTooltip(WarehouseProductionScreen screen, Point point) {
        @SuppressWarnings("unchecked")
        List<Component> tooltip = (List<Component>) invoke(PRODUCTION_TOOLTIP_AT, screen, (int) point.x(),
                (int) point.y());
        return tooltip;
    }

    /**
     * The centre of the status mark of row {@code row} in the stock keeper's screen — the mark a click on lets a paused
     * rule order again (M15 part 2) — checked with the screen's own hit tests for the row and for the mark.
     */
    static Point keeperStatusMark(WarehouseStockKeeperScreen screen, int row) {
        StockKeeperMenuLayout layout = screen.getMenu().layout();
        int line = row - screen.scroll();
        if (line < 0 || line >= layout.visibleRows())
            throw new VisualTestException("row " + row + " is not on screen (scroll " + screen.scroll() + ")");
        Point point = new Point(
                screen.getGuiLeft() + layout.statusX() + StockKeeperMenuLayout.STATUS_WIDTH / 2.0,
                screen.getGuiTop() + layout.rowY(line) + StockKeeperMenuLayout.SLOT / 2.0);
        int hitRow = (Integer) invoke(KEEPER_ROW_AT, screen, point.x(), point.y());
        if (hitRow != row)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on row " + hitRow + ", not "
                    + row);
        // The number fields end exactly where the mark starts, so a point the field hit test still claims would be
        // read as "a click on the reserve" instead of "a click on the mark".
        int hitField = (Integer) invoke(KEEPER_FIELD_AT, screen, point.x(), row);
        if (hitField != NO_NUMBER_FIELD)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on number field " + hitField
                    + " rather than on the status mark");
        if (!(Boolean) invoke(KEEPER_OVER_STATUS, screen, point.x(), point.y(), row))
            throw new VisualTestException("the keeper screen's hit test does not put " + point + " on the status mark "
                    + "of row " + row);
        return point;
    }

    /** The centre of pattern cell {@code cell} of the production screen, checked with the screen's own hit test. */
    static Point productionCell(WarehouseProductionScreen screen, int cell) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.patternCellX(cell) + ProductionMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.patternCellY(cell) + ProductionMenuLayout.SLOT / 2.0);
        int hit = (Integer) invoke(PRODUCTION_CELL_AT, screen, point.x(), point.y());
        if (hit != cell)
            throw new VisualTestException("the production screen's hit test puts " + point + " on cell " + hit
                    + ", not " + cell);
        return point;
    }

    /**
     * The centre of the result cell of the production screen, checked with the screen's own hit test: where a held
     * filled bucket sets a fluid result and the wheel steps its millibuckets (issue #82).
     */
    static Point productionResultCell(WarehouseProductionScreen screen) {
        return productionCell(screen, ProductionMenuLayout.RESULT_CELL);
    }

    /**
     * The centre of fluid cell {@code cell} (0 or 1, issue #55) of the production screen, checked with the screen's own
     * hit test.
     */
    static Point productionFluidCell(WarehouseProductionScreen screen, int cell) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.fluidCellX(cell) + ProductionMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.fluidCellY(cell) + ProductionMenuLayout.SLOT / 2.0);
        int hit = screen.fluidCellAt(point.x(), point.y());
        if (hit != cell)
            throw new VisualTestException("the production screen's hit test puts " + point + " on fluid cell " + hit
                    + ", not " + cell);
        return point;
    }

    /**
     * The centre of the tab of pattern slot {@code pattern} of the production screen, checked with the screen's own hit
     * test. A click there selects the slot; a cursor resting there draws the slot's tooltip, which names why a Crafter
     * Feeder skips it (issue #34). With a scrolling strip (issue #35) the tab sits where the screen's current scroll
     * puts it, and a tab scrolled out of view fails, because the screen's own hit test does not find it there.
     */
    static Point productionTab(WarehouseProductionScreen screen, int pattern) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.tabX(pattern) + ProductionMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.tabY(pattern, screen.tabScroll()) + ProductionMenuLayout.SLOT / 2.0);
        int hit = screen.tabAt(point.x(), point.y());
        if (hit != pattern)
            throw new VisualTestException("the production screen's hit test puts " + point + " on tab " + hit
                    + ", not " + pattern + " (tab scroll " + screen.tabScroll() + ")");
        return point;
    }

    /**
     * The centre of the production screen's pattern tab strip, the mouse wheel's target for scrolling it (issue #35),
     * checked with the screen's own hit test.
     */
    static Point productionTabStrip(WarehouseProductionScreen screen) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.tabStripX() + layout.tabStripWidth() / 2.0,
                screen.getGuiTop() + layout.tabStripY() + layout.tabStripHeight() / 2.0);
        if (!screen.isOverTabStrip(point.x(), point.y()))
            throw new VisualTestException("the production screen's hit test does not put " + point + " on its tab strip");
        return point;
    }

    /**
     * The centre of the arrow between the selected pattern's grid and its result, checked with the screen's own hit
     * test: the place a refused pattern draws its red cross and explains it (issue #34).
     */
    static Point productionArrow(WarehouseProductionScreen screen) {
        ProductionMenuLayout layout = (ProductionMenuLayout) get(PRODUCTION_LAYOUT, screen);
        Point point = new Point(screen.getGuiLeft() + layout.arrowX() + ProductionMenuLayout.ARROW_WIDTH / 2.0,
                screen.getGuiTop() + layout.patternCellY(ProductionMenuLayout.RESULT_CELL)
                        + ProductionMenuLayout.SLOT / 2.0);
        if (!(Boolean) invoke(PRODUCTION_OVER_ARROW, screen, point.x(), point.y()))
            throw new VisualTestException("the production screen's hit test does not put " + point + " on its arrow");
        return point;
    }

    /**
     * The centre of the item cell of keeper row {@code row}, where a click with an item on the cursor writes that row's
     * item (issue #40: a Package Filter makes a package row), checked with the screen's own hit tests for the row, the
     * number fields and the cell.
     */
    static Point keeperItemCell(WarehouseStockKeeperScreen screen, int row) {
        StockKeeperMenuLayout layout = screen.getMenu().layout();
        int line = row - screen.scroll();
        if (line < 0 || line >= layout.visibleRows())
            throw new VisualTestException("row " + row + " is not on screen (scroll " + screen.scroll() + ")");
        Point point = new Point(screen.getGuiLeft() + layout.slotX() + StockKeeperMenuLayout.SLOT / 2.0,
                screen.getGuiTop() + layout.rowY(line) + StockKeeperMenuLayout.SLOT / 2.0);
        int hitRow = (Integer) invoke(KEEPER_ROW_AT, screen, point.x(), point.y());
        if (hitRow != row)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on row " + hitRow + ", not "
                    + row);
        int hitField = (Integer) invoke(KEEPER_FIELD_AT, screen, point.x(), row);
        if (hitField != NO_NUMBER_FIELD)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on number field " + hitField
                    + " rather than on the item cell");
        if (!(Boolean) invoke(KEEPER_OVER_CELL, screen, point.x(), point.y(), row))
            throw new VisualTestException("the keeper screen's hit test does not put " + point + " on the item cell of "
                    + "row " + row);
        return point;
    }

    /**
     * The centre of the unit switch of keeper row {@code row} (M31, issue #21), checked with the screen's own hit tests
     * for the row, the number fields and the switch.
     */
    static Point keeperUnitSwitch(WarehouseStockKeeperScreen screen, int row) {
        int[] centre = screen.unitSwitchCentre(row).orElseThrow(() -> new VisualTestException(
                "row " + row + " draws no unit switch (scroll " + screen.scroll() + ")"));
        Point point = new Point(centre[0], centre[1]);
        int hitRow = (Integer) invoke(KEEPER_ROW_AT, screen, point.x(), point.y());
        if (hitRow != row)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on row " + hitRow + ", not "
                    + row);
        int hitField = (Integer) invoke(KEEPER_FIELD_AT, screen, point.x(), row);
        if (hitField != NO_NUMBER_FIELD)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on number field " + hitField
                    + " rather than on the unit switch");
        if (!(Boolean) invoke(KEEPER_OVER_UNIT, screen, point.x(), point.y(), row))
            throw new VisualTestException("the keeper screen's hit test does not put " + point + " on the unit switch "
                    + "of row " + row);
        return point;
    }

    /**
     * The centre of one of the three number fields of row {@code row} in the stock keeper's screen, checked with the
     * screen's own hit tests for the row and the field.
     *
     * @param field {@link StockKeeperMenuLayout#FIELD_MINIMUM}, {@code FIELD_MAXIMUM} or {@code FIELD_RESERVE}
     */
    static Point keeperNumberField(WarehouseStockKeeperScreen screen, int row, int field) {
        StockKeeperMenuLayout layout = screen.getMenu().layout();
        int line = row - screen.scroll();
        if (line < 0 || line >= layout.visibleRows())
            throw new VisualTestException("row " + row + " is not on screen (scroll " + screen.scroll() + ")");
        Point point = new Point(
                screen.getGuiLeft() + layout.numberX(field) + StockKeeperMenuLayout.NUMBER_WIDTH / 2.0,
                screen.getGuiTop() + layout.rowY(line) + StockKeeperMenuLayout.SLOT / 2.0);
        int hitRow = (Integer) invoke(KEEPER_ROW_AT, screen, point.x(), point.y());
        if (hitRow != row)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on row " + hitRow + ", not "
                    + row);
        int hitField = (Integer) invoke(KEEPER_FIELD_AT, screen, point.x(), row);
        if (hitField != field)
            throw new VisualTestException("the keeper screen's hit test puts " + point + " on field " + hitField
                    + ", not " + field);
        return point;
    }

    /**
     * Every line of the terminal's confirmation panel as it is drawn: the title, the costs, the note that Ctrl skips
     * the question, and the "the warehouse has changed" line of a repeated one.
     * <p>
     * {@code WarehouseTerminalScreen#confirmationQuestion} is the public one-component form for a log line; the panel
     * itself draws these, so a check about what a player <b>reads</b> asks for these.
     */
    static List<Component> terminalConfirmationLines(WarehouseTerminalScreen screen) {
        RequestConfirmation<ItemKey> question = screen.confirmation();
        if (question == null)
            throw new VisualTestException("the terminal is not asking anything, so it draws no panel");
        @SuppressWarnings("unchecked")
        List<Component> lines = (List<Component>) invoke(TERMINAL_CONFIRM_LINES, screen, question);
        return lines;
    }

    /**
     * The tooltip the stock keeper's screen draws for a mouse at {@code point} — the row's own words, which only exist
     * while a cursor rests on it. The scenario hovers the point first, so the shot shows what this reads.
     */
    static List<Component> keeperTooltip(WarehouseStockKeeperScreen screen, Point point) {
        @SuppressWarnings("unchecked")
        List<Component> tooltip = (List<Component>) invoke(KEEPER_TOOLTIP_AT, screen, (int) point.x(), (int) point.y());
        return tooltip;
    }

    /**
     * The centre of the item cell of row {@code row} in the Warehouse Optimizer's screen (issue #46), the cell an item
     * on the cursor writes into and an empty hand clears, checked with the screen's own hit tests for the row, the cell
     * and the status pip.
     */
    static Point optimizerCell(WarehouseOptimizerScreen screen, int row) {
        int[] centre = screen.cellCentre(row).orElseThrow(() -> new VisualTestException(
                "optimizer row " + row + " is not on screen (scroll " + screen.scroll() + ")"));
        Point point = new Point(centre[0], centre[1]);
        requireOptimizerRow(screen, point, row);
        if (!(Boolean) invoke(OPTIMIZER_OVER_CELL, screen, point.x(), point.y(), row))
            throw new VisualTestException("the optimizer screen's hit test does not put " + point + " on the cell of "
                    + "row " + row);
        if ((Boolean) invoke(OPTIMIZER_OVER_STATUS, screen, point.x(), point.y(), row))
            throw new VisualTestException("the optimizer screen's hit test puts " + point + " on the pip of row " + row);
        return point;
    }

    /**
     * The centre of the status pip of row {@code row} in the Warehouse Optimizer's screen, the row's own Optimise,
     * checked with the screen's own hit tests for the row, the pip and the cell.
     */
    static Point optimizerPip(WarehouseOptimizerScreen screen, int row) {
        int[] centre = screen.pipCentre(row).orElseThrow(() -> new VisualTestException(
                "optimizer row " + row + " is not on screen (scroll " + screen.scroll() + ")"));
        Point point = new Point(centre[0], centre[1]);
        requireOptimizerRow(screen, point, row);
        if (!(Boolean) invoke(OPTIMIZER_OVER_STATUS, screen, point.x(), point.y(), row))
            throw new VisualTestException("the optimizer screen's hit test does not put " + point + " on the pip of "
                    + "row " + row);
        if ((Boolean) invoke(OPTIMIZER_OVER_CELL, screen, point.x(), point.y(), row))
            throw new VisualTestException("the optimizer screen's hit test puts " + point + " on the cell of row " + row);
        return point;
    }

    /** The centre of the optimizer's list cell, which reads a clipboard on the cursor, checked with its hit test. */
    static Point optimizerListCell(WarehouseOptimizerScreen screen) {
        int[] centre = screen.listCellCentre();
        Point point = new Point(centre[0], centre[1]);
        if (!(Boolean) invoke(OPTIMIZER_OVER_LIST_CELL, screen, point.x(), point.y()))
            throw new VisualTestException("the optimizer screen's hit test does not put " + point + " on its list cell");
        if ((Integer) invoke(OPTIMIZER_ROW_AT, screen, point.x(), point.y()) != NO_OPTIMIZER_ROW)
            throw new VisualTestException("the optimizer's list cell at " + point + " lies on an item row");
        return point;
    }

    /**
     * The centre of the optimizer's Optimise button, checked against the button itself (a widget answers its own click)
     * and against the cancel mark and the list cell beside it, so the click can be nothing else.
     */
    static Point optimizerOptimiseButton(WarehouseOptimizerScreen screen) {
        IconButton button = (IconButton) get(OPTIMIZER_BUTTON, screen);
        Point point = centre(button);
        int[] drawn = screen.optimiseCentre();
        if (Math.abs(point.x() - drawn[0]) > 1.0 || Math.abs(point.y() - drawn[1]) > 1.0)
            throw new VisualTestException("the Optimise button stands at " + point + " but the layout puts it at ("
                    + drawn[0] + ", " + drawn[1] + ")");
        if (!button.visible || !button.active || !button.isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the Optimise button does not take a click at " + point);
        if ((Boolean) invoke(OPTIMIZER_OVER_CANCEL, screen, point.x(), point.y())
                || (Boolean) invoke(OPTIMIZER_OVER_LIST_CELL, screen, point.x(), point.y()))
            throw new VisualTestException("the Optimise button at " + point + " overlaps the cancel mark or the list "
                    + "cell");
        return point;
    }

    /**
     * The centre of the optimizer's Merge button (issue #57), checked against the button itself and against the
     * Optimise button and the cancel mark beside it.
     */
    static Point optimizerMergeButton(WarehouseOptimizerScreen screen) {
        IconButton button = (IconButton) get(OPTIMIZER_MERGE_BUTTON, screen);
        Point point = centre(button);
        int[] drawn = screen.mergeCentre();
        if (Math.abs(point.x() - drawn[0]) > 1.0 || Math.abs(point.y() - drawn[1]) > 1.0)
            throw new VisualTestException("the Merge button stands at " + point + " but the layout puts it at ("
                    + drawn[0] + ", " + drawn[1] + ")");
        if (!button.visible || !button.active || !button.isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the Merge button does not take a click at " + point);
        if (((IconButton) get(OPTIMIZER_BUTTON, screen)).isMouseOver(point.x(), point.y())
                || (Boolean) invoke(OPTIMIZER_OVER_CANCEL, screen, point.x(), point.y()))
            throw new VisualTestException("the Merge button at " + point + " overlaps the Optimise button or the "
                    + "cancel mark");
        return point;
    }

    /**
     * The centre of the places number of row {@code row} in the optimizer's screen (issue #57), the row's own Merge,
     * checked with the screen's own hit tests for the row, the places number, the cell and the pip.
     */
    static Point optimizerPlaces(WarehouseOptimizerScreen screen, int row) {
        int[] centre = screen.placesCentre(row).orElseThrow(() -> new VisualTestException(
                "optimizer row " + row + " is not on screen (scroll " + screen.scroll() + ")"));
        Point point = new Point(centre[0], centre[1]);
        requireOptimizerRow(screen, point, row);
        if (!(Boolean) invoke(OPTIMIZER_OVER_PLACES, screen, point.x(), point.y(), row))
            throw new VisualTestException("the optimizer screen's hit test does not put " + point + " on the places "
                    + "number of row " + row);
        if ((Boolean) invoke(OPTIMIZER_OVER_CELL, screen, point.x(), point.y(), row)
                || (Boolean) invoke(OPTIMIZER_OVER_STATUS, screen, point.x(), point.y(), row))
            throw new VisualTestException("the places number of row " + row + " at " + point + " overlaps the cell "
                    + "or the pip");
        return point;
    }

    /**
     * The centre of the red cancel mark at the right end of the optimizer's status text, checked with its hit test and
     * against the Optimise button beside it. The screen only answers it while an order runs.
     */
    static Point optimizerCancelMark(WarehouseOptimizerScreen screen) {
        int[] centre = screen.cancelCentre();
        Point point = new Point(centre[0], centre[1]);
        if (!(Boolean) invoke(OPTIMIZER_OVER_CANCEL, screen, point.x(), point.y()))
            throw new VisualTestException("the optimizer screen's hit test does not put " + point + " on its cancel "
                    + "mark");
        if (((IconButton) get(OPTIMIZER_BUTTON, screen)).isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the cancel mark at " + point + " lies on the Optimise button");
        return point;
    }

    /** The tooltip the optimizer's screen draws for a mouse at {@code point}; the scenario hovers the point first. */
    static List<Component> optimizerTooltip(WarehouseOptimizerScreen screen, Point point) {
        @SuppressWarnings("unchecked")
        List<Component> tooltip = (List<Component>) invoke(OPTIMIZER_TOOLTIP_AT, screen, (int) point.x(),
                (int) point.y());
        return tooltip;
    }

    /** What the optimizer's status row says before it is fitted to its room, so a run can measure it. */
    static Component optimizerStatusLine(WarehouseOptimizerScreen screen) {
        return (Component) invoke(OPTIMIZER_STATUS_LINE, screen);
    }

    private static void requireOptimizerRow(WarehouseOptimizerScreen screen, Point point, int row) {
        int hit = (Integer) invoke(OPTIMIZER_ROW_AT, screen, point.x(), point.y());
        if (hit != row)
            throw new VisualTestException("the optimizer screen's hit test puts " + point + " on row " + hit + ", not "
                    + row);
    }

    /**
     * The centre of the menu slot showing hotbar slot {@code hotbarIndex} of the player's inventory, checked with the
     * container screen's own slot lookup.
     */
    static Point hotbarSlot(AbstractContainerScreen<?> screen, int hotbarIndex) {
        for (Slot slot : screen.getMenu().slots) {
            if (!(slot.container instanceof Inventory) || slot.getContainerSlot() != hotbarIndex)
                continue;
            Point point = new Point(screen.getGuiLeft() + slot.x + SLOT_CENTRE,
                    screen.getGuiTop() + slot.y + SLOT_CENTRE);
            if (invoke(FIND_SLOT, screen, point.x(), point.y()) != slot)
                throw new VisualTestException("the screen's slot lookup does not find hotbar slot " + hotbarIndex + " at "
                        + point);
            return point;
        }
        throw new VisualTestException("the screen shows no slot for hotbar slot " + hotbarIndex);
    }

    // --- the List Desk (issue #59) ------------------------------------------------------------------------------------

    /**
     * The centre of the grid cell of entry {@code index} of the List Desk, checked with the screen's own hit test
     * ({@code cellAt}) and checked to be no menu slot. Scrolling the entry into view is the scenario's job: an entry
     * outside the shown rows fails here.
     */
    static Point listDeskCell(ListDeskScreen screen, int index) {
        if (index < 0)
            throw new VisualTestException("the List Desk has no entry " + index);
        return listDeskGridCell(screen, index, "entry " + index);
    }

    /** The centre of the List Desk's "+" cell after the last entry, checked with the screen's own hit test. */
    static Point listDeskAddCell(ListDeskScreen screen) {
        return listDeskGridCell(screen, ListDeskScreen.ADD_CELL, "the \"+\" cell");
    }

    private static Point listDeskGridCell(ListDeskScreen screen, int cell, String what) {
        Rect2i area = screen.cellArea(cell).orElseThrow(() -> new VisualTestException("the List Desk does not show "
                + what + " (lines " + screen.shownLines().size() + ", scroll " + screen.scroll() + ")"));
        Point point = centre(area);
        int hit = screen.cellAt(point.x(), point.y());
        if (hit != cell)
            throw new VisualTestException("the List Desk's hit test puts " + point + " on cell " + hit + ", not on "
                    + what);
        if (screen.buttonAt(point.x(), point.y()).isPresent() || screen.isOverAmountField(point.x(), point.y()))
            throw new VisualTestException("a button or the amount field of the List Desk also claims " + what + " at "
                    + point);
        requireNoSlot(screen, point, what);
        return point;
    }

    /** The centre of one of the List Desk's buttons (Load, Write, Clear), checked with the screen's own hit test. */
    static Point listDeskButton(ListDeskScreen screen, ListDeskButton button) {
        Point point = centre(screen.buttonArea(button));
        if (!screen.buttonAt(point.x(), point.y()).filter(button::equals).isPresent())
            throw new VisualTestException("the List Desk's hit test puts " + point + " on "
                    + screen.buttonAt(point.x(), point.y()) + ", not on " + button);
        if (screen.cellAt(point.x(), point.y()) != ListDeskScreen.NO_CELL
                || screen.isOverAmountField(point.x(), point.y()))
            throw new VisualTestException("a cell or the amount field of the List Desk also claims the " + button
                    + " button at " + point);
        requireNoSlot(screen, point, "the " + button + " button");
        return point;
    }

    /**
     * The centre of fluid cell {@code index} (of the fluids the search lets through) in a fluid filling station's
     * screen (ADR-095), checked against the screen's own hit test; no slot and not the search field lie under it.
     */
    static Point fillingFluidCell(FluidFillingScreen screen, int index) {
        Rect2i area = screen.cellArea(index).orElseThrow(() -> new VisualTestException("the filling station shows no "
                + "fluid cell " + index + " (fluids " + screen.shownFluids().size() + ", scroll " + screen.scroll()
                + ")"));
        Point point = centre(area);
        int hit = screen.cellAt(point.x(), point.y());
        if (hit != index)
            throw new VisualTestException("the filling station's hit test puts " + point + " on cell " + hit
                    + ", not on fluid " + index);
        if (screen.searchBox().isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the search field also claims fluid cell " + index + " at " + point);
        requireNoSlot(screen, point, "fluid cell " + index);
        return point;
    }

    /** The centre of a fluid filling station's search field (ADR-095); no slot and no fluid cell lie under it. */
    static Point fillingSearch(FluidFillingScreen screen) {
        Point point = centre(screen.searchBox());
        if (!screen.searchBox().isMouseOver(point.x(), point.y()))
            throw new VisualTestException("the filling station's search field does not claim its own centre " + point);
        if (screen.cellAt(point.x(), point.y()) != -1)
            throw new VisualTestException("a fluid cell also claims the search field at " + point);
        requireNoSlot(screen, point, "the search field");
        return point;
    }

    /**
     * The centre of the List Desk's amount field, checked with the screen's own hit test. The field is drawn only while
     * an entry is selected, and a click on a hidden field does nothing, so a hidden one fails here.
     */
    static Point listDeskAmountField(ListDeskScreen screen) {
        if (screen.selected() == ListDeskScreen.NO_CELL)
            throw new VisualTestException("the List Desk selects no entry, so it draws no amount field");
        Point point = centre(screen.amountFieldArea());
        if (!screen.isOverAmountField(point.x(), point.y()))
            throw new VisualTestException("the List Desk's hit test does not put " + point + " on its amount field");
        if (screen.cellAt(point.x(), point.y()) != ListDeskScreen.NO_CELL
                || screen.buttonAt(point.x(), point.y()).isPresent())
            throw new VisualTestException("a cell or a button of the List Desk also claims the amount field at "
                    + point);
        requireNoSlot(screen, point, "the amount field");
        return point;
    }

    /**
     * The centre of the List Desk's page numbers, where the wheel scrolls the rows, checked with the screen's own hit
     * test and checked to be no cell.
     */
    static Point listDeskScrollZone(ListDeskScreen screen) {
        Point point = centre(screen.scrollZoneArea());
        if (!screen.isOverScrollZone(point.x(), point.y()))
            throw new VisualTestException("the List Desk's hit test does not put " + point + " on its scroll zone");
        if (screen.cellAt(point.x(), point.y()) != ListDeskScreen.NO_CELL)
            throw new VisualTestException("a cell of the List Desk also claims the scroll zone at " + point);
        requireNoSlot(screen, point, "the scroll zone");
        return point;
    }

    /** The tooltip the List Desk draws for a mouse at {@code point}; the scenario hovers the point first. */
    static List<Component> listDeskTooltip(ListDeskScreen screen, Point point) {
        @SuppressWarnings("unchecked")
        List<Component> tooltip = (List<Component>) invoke(LIST_DESK_TOOLTIP_AT, screen, (int) point.x(),
                (int) point.y());
        return tooltip;
    }

    /** The one or two lines the List Desk's status row draws, before they are fitted to the row. */
    static List<Component> listDeskStatusLines(ListDeskScreen screen) {
        @SuppressWarnings("unchecked")
        List<Component> lines = (List<Component>) invoke(LIST_DESK_STATUS_LINES, screen);
        return lines;
    }

    /** The ARGB colour the List Desk draws its status row in. */
    static int listDeskStatusColor(ListDeskScreen screen) {
        return (Integer) invoke(LIST_DESK_STATUS_COLOR, screen);
    }

    /** The text the List Desk's amount field has selected (all of it right after the first click into it). */
    static String listDeskAmountHighlight(ListDeskScreen screen) {
        EditBox field = (EditBox) get(LIST_DESK_AMOUNT_FIELD, screen);
        return field == null ? "" : field.getHighlighted();
    }

    private static Point centre(Rect2i area) {
        return new Point(area.getX() + area.getWidth() / 2.0, area.getY() + area.getHeight() / 2.0);
    }

    private static void requireNoSlot(AbstractContainerScreen<?> screen, Point point, String what) {
        if (invoke(FIND_SLOT, screen, point.x(), point.y()) != null)
            throw new VisualTestException("a menu slot lies under " + what + " at " + point);
    }

    // --- reflection ------------------------------------------------------------------------------------------------

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException("cannot reach " + owner.getName() + "#" + name, error);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            Method method = owner.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException("cannot reach " + owner.getName() + "#" + name, error);
        }
    }

    /** The height of a confirmation button, read from the screen's own constant. */
    private static Object get(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException error) {
            throw new VisualTestException("cannot read " + field + ": " + error);
        }
    }

    private static void set(Field field, Object owner, double value) {
        try {
            field.setDouble(owner, value);
        } catch (IllegalAccessException error) {
            throw new VisualTestException("cannot write " + field + ": " + error);
        }
    }

    private static Object invoke(Method method, Object owner, Object... arguments) {
        try {
            return method.invoke(owner, arguments);
        } catch (IllegalAccessException error) {
            throw new VisualTestException("cannot call " + method + ": " + error);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime)
                throw runtime;
            throw new VisualTestException("calling " + method + " failed: " + cause);
        }
    }
}
