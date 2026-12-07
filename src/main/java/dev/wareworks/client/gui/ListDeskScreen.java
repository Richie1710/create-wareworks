package dev.wareworks.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.gui.AllGuiTextures;
import com.simibubi.create.foundation.gui.menu.AbstractSimiContainerScreen;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskAction;
import dev.wareworks.content.listdesk.ListDeskAmountInput;
import dev.wareworks.content.listdesk.ListDeskArming;
import dev.wareworks.content.listdesk.ListDeskButton;
import dev.wareworks.content.listdesk.ListDeskClipboard;
import dev.wareworks.content.listdesk.ListDeskMenu;
import dev.wareworks.content.listdesk.ListDeskMenuLayout;
import dev.wareworks.content.listdesk.ListDeskMenuLayout.Box;
import dev.wareworks.content.listdesk.ListDeskStatus;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.ListDeskLimits;
import dev.wareworks.core.terminal.CountFormat;
import dev.wareworks.network.ListDeskActionPayload;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.gui.UIRenderHelper;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.createmod.catnip.lang.LangNumberFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The List Desk's screen (issue #59, spec §5.2 to §5.7).
 * <p>
 * <b>The grid</b> shows the desk's list as ghosts, {@value ListDeskMenuLayout#COLUMNS} to a row, one row being one
 * clipboard page (its number left of it), with a "+" cell after the last entry while the list has room. Nothing in it
 * moves an item: a left click with an item on the cursor puts that item's ghost into the cell (on "+": appends it), a
 * left click with an empty hand selects the cell, a right click removes it, the wheel over a filled cell changes its
 * amount (Shift: by a stack of the item), and Shift-clicking an item in the inventory appends its ghost. An item the
 * list already has is not sent: its cell is selected and the status line says so. Every edit of a line carries the key
 * this screen showed at that index, so the server refuses an edit aimed at a line that has moved (Review Focus 6).
 * <p>
 * <b>The detail line</b> shows the selected cell's name, an amount field and the amount in stacks of the item. A click
 * on the field selects its whole text, so the first digit typed replaces it; the field takes digits only
 * ({@link ListDeskAmountInput}). Enter or leaving the field sends the amount (an empty field restores it); Escape first
 * leaves the field and drops what was typed, only a second Escape closes the window. While the field has focus every
 * other key goes to it, so the inventory key does not close the window.
 * <p>
 * <b>The buttons</b> Load, Write and Clear ask for a second click where something would be lost (Write onto a
 * clipboard with writing, Load into a list that is not empty, Clear always): the first click turns the button red with
 * its question for {@value ListDeskMenuLayout#ARM_TICKS} ticks, the second sends the confirmed action
 * ({@link ListDeskArming}). Any other click, the time running out or another stack in the clipboard slot drops it.
 * <p>
 * <b>The status line</b> shows what this player's last action came to, as the server last sent it, until the next
 * action changes it; the hint while there was none.
 */
public class ListDeskScreen extends AbstractSimiContainerScreen<ListDeskMenu> {
    /** No cell under the point. */
    public static final int NO_CELL = -1;
    /** The "+" cell after the last entry. */
    public static final int ADD_CELL = -2;

    private static final int ITEM_INSET = 1;
    private static final int DOT_SIZE = 2;
    private static final float COUNT_SCALE = 0.75F;
    private static final int COUNT_SHIFT_Z = 200;
    private static final int FIELD_TEXT_INSET = 2;
    /** Client ticks a wheel step's amount is shown before the shown lines count again (the server may drop it). */
    private static final int PENDING_TICKS = 20;

    private static final int COLOR_TITLE = 0xFFFBDC7D;
    private static final int COLOR_TEXT = 0xFFEEEEEE;
    private static final int COLOR_DIM = 0xFFA0A0A0;
    private static final int COLOR_OFF = 0xFF707070;
    private static final int COLOR_DONE = 0xFF5CD65C;
    private static final int COLOR_WARNING = 0xFFFFAA33;
    private static final int COLOR_REFUSED = 0xFFFF5555;
    private static final int COLOR_CELL_HOVER = 0x60FFFFFF;
    private static final int COLOR_CELL_EMPTY = 0x30000000;
    private static final int COLOR_SELECTED = 0xFFFBDC7D;
    private static final int COLOR_DOT = 0xFFFFAA33;
    private static final int COLOR_FIELD = 0xFF202020;
    private static final int COLOR_FIELD_EDGE = 0xFF8B8B8B;
    private static final int COLOR_SCROLL_TRACK = 0x40000000;
    private static final int COLOR_SCROLL_THUMB = 0xFFA0A0A0;
    private static final int COLOR_BUTTON_EDGE = 0xFF2A2116;
    private static final int COLOR_BUTTON = 0xFF6E5A3A;
    private static final int COLOR_BUTTON_HOVER = 0xFF8C7450;
    private static final int COLOR_BUTTON_OFF = 0xFF4A4A4A;
    private static final int COLOR_BUTTON_ARMED = 0xFFA82424;
    private static final int COLOR_BUTTON_ARMED_HOVER = 0xFFC83838;

    private final ListDeskArming<ItemStack> arming = new ListDeskArming<>(ItemStack::matches);

    private ListDeskMenuLayout layout;
    private EditBox amountField;
    private int scroll;
    private int selected = NO_CELL;
    /** The entry the selection follows: after a push it is found again wherever it moved, or the selection ends. */
    @Nullable
    private ItemKey selectedKey;
    /** The shown lines when the selection was made, so a selection waiting for its line ends at the next push. */
    @Nullable
    private List<DeskLine<ItemKey>> selectionBase;
    private long clientTicks;
    /** Fractional wheel notches over one cell, sent once they add up to a whole one (vanilla's hotbar does the same). */
    private double wheelRest;
    private int wheelCell = NO_CELL;

    /** Whether the amount field is being typed into: set when it gains focus, cleared by Enter, Escape or leaving it. */
    private boolean editing;
    private int editIndex = NO_CELL;
    @Nullable
    private ItemKey editKey;
    private int editAmount;

    /** A message this screen decided itself ("already listed"), shown until the server's status or an action changes. */
    @Nullable
    private ListDeskStatus localStatus;
    @Nullable
    private ListDeskStatus localStatusBase;

    /** The amount the last wheel step sent, shown until the next push replaces the shown lines. */
    @Nullable
    private Pending pending;

    private record Pending(int index, ItemKey key, int amount, List<DeskLine<ItemKey>> base, long tick) {
    }

    public ListDeskScreen(ListDeskMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    protected void init() {
        layout = menu.layout();
        setWindowSize(ListDeskMenuLayout.WIDTH, layout.height());
        super.init();
        Box field = layout.amountField();
        amountField = new EditBox(font, leftPos + field.x() + FIELD_TEXT_INSET, topPos + field.y() + 2,
                field.width() - 2 * FIELD_TEXT_INSET, field.height() - 2,
                WareworksLang.translateDirect(WareworksLang.LIST_DESK_AMOUNT));
        amountField.setBordered(false);
        amountField.setMaxLength(ListDeskMenuLayout.AMOUNT_DIGITS);
        amountField.setFilter(ListDeskAmountInput::isValid);
        amountField.setTextColor(COLOR_TEXT);
        amountField.setHint(WareworksLang.translateDirect(WareworksLang.LIST_DESK_AMOUNT).copy()
                .withStyle(ChatFormatting.DARK_GRAY));
        amountField.setVisible(false);
        addRenderableWidget(amountField);
        editing = false;
        clampScroll();
        syncField();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        clientTicks++;
        // Leaving the field by any other way than a click or a key still sends what was typed; reaching it by any
        // other way than a click (keyboard navigation) starts an edit like a click does.
        if (editing && !editedLineIsShown())
            discardField(); // another player removed or replaced the line: nothing left to type into
        else if (editing && !amountField.isFocused())
            commitField();
        else if (!editing && amountField.isFocused())
            focusField();
        clampScroll();
        syncField();
    }

    // --- readers (dev harness, JEI) ---------------------------------------------------------------------------------

    /** The lines the server last sent. */
    public List<DeskLine<ItemKey>> shownLines() {
        return menu.shownLines();
    }

    /** The selected entry, or {@link #NO_CELL}. */
    public int selected() {
        if (selectedKey == null)
            return NO_CELL;
        List<DeskLine<ItemKey>> lines = shownLines();
        if (selected >= 0 && selected < lines.size() && lines.get(selected).key().equals(selectedKey))
            return selected;
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).key().equals(selectedKey)) {
                selected = index;
                return index;
            }
        }
        if (lines != selectionBase) {
            // A push came and the entry is not in it (removed, or an addition the server refused).
            selected = NO_CELL;
            selectedKey = null;
            selectionBase = null;
            return NO_CELL;
        }
        // Waiting for the push that brings the entry (an addition, a replaced ghost): the cell stays selected.
        return selected >= 0 && selected < lines.size() ? selected : NO_CELL;
    }

    /** The first grid row shown. */
    public int scroll() {
        return scroll;
    }

    /** The armed button, if one is armed for the clipboard now in the slot. */
    public Optional<ListDeskButton> armed() {
        return arming.armed(slotStack(), clientTicks);
    }

    /** What the amount field holds. */
    public String amountText() {
        return amountField == null ? "" : amountField.getValue();
    }

    /** The status line's first line. */
    public Component statusLine() {
        return statusLines().get(0);
    }

    /**
     * Every counter of the last load that left something out, one sentence each, for a partly loaded list and for a
     * load that found nothing to take; empty otherwise.
     */
    public List<Component> statusTooltip() {
        ListDeskStatus status = shownStatus();
        if (status.kind() != ListDeskStatus.Kind.LOADED_PARTLY && status.kind() != ListDeskStatus.Kind.NOTHING_TO_LOAD)
            return List.of();
        return counterSentences(status);
    }

    // --- areas (screen space) ---------------------------------------------------------------------------------------

    /** The entry index of the visible filled cell at the point, {@link #ADD_CELL} or {@link #NO_CELL}. */
    public int cellAt(double mouseX, double mouseY) {
        for (int row = 0; row < ListDeskMenuLayout.VISIBLE_ROWS; row++) {
            for (int column = 0; column < ListDeskMenuLayout.COLUMNS; column++) {
                if (!onScreen(layout.cell(row, column)).contains(mouseX, mouseY))
                    continue;
                return cellOfIndex((scroll + row) * ListDeskMenuLayout.COLUMNS + column);
            }
        }
        return NO_CELL;
    }

    /** Where {@code cell} (an entry index or {@link #ADD_CELL}) is drawn; empty while it is not shown. */
    public Optional<Rect2i> cellArea(int cell) {
        int size = shownLines().size();
        int index = cell == ADD_CELL ? (size < ListDeskLimits.MAX_ENTRIES ? size : -1) : cell;
        if (index < 0 || index > size || (index == size && cell != ADD_CELL))
            return Optional.empty();
        int row = index / ListDeskMenuLayout.COLUMNS - scroll;
        if (row < 0 || row >= ListDeskMenuLayout.VISIBLE_ROWS)
            return Optional.empty();
        return Optional.of(rect(layout.cell(row, index % ListDeskMenuLayout.COLUMNS)));
    }

    /** Every visible filled cell and the "+" cell, computed now (JEI's ghost targets). */
    public List<Rect2i> ghostTargetAreas() {
        List<Rect2i> areas = new ArrayList<>();
        int size = shownLines().size();
        for (int index = 0; index < size; index++)
            cellArea(index).ifPresent(areas::add);
        cellArea(ADD_CELL).ifPresent(areas::add);
        return areas;
    }

    /** The button at the point. */
    public Optional<ListDeskButton> buttonAt(double mouseX, double mouseY) {
        for (ListDeskButton button : ListDeskButton.values())
            if (onScreen(layout.button(button)).contains(mouseX, mouseY))
                return Optional.of(button);
        return Optional.empty();
    }

    /** Where {@code button} is drawn. */
    public Rect2i buttonArea(ListDeskButton button) {
        return rect(layout.button(button));
    }

    /** Whether the point is over the amount field. */
    public boolean isOverAmountField(double mouseX, double mouseY) {
        return onScreen(layout.amountField()).contains(mouseX, mouseY);
    }

    /** Where the amount field is drawn. */
    public Rect2i amountFieldArea() {
        return rect(layout.amountField());
    }

    /** Whether the point is where the wheel scrolls the rows: the page numbers or the scroll bar. */
    public boolean isOverScrollZone(double mouseX, double mouseY) {
        return onScreen(layout.pageLabels()).contains(mouseX, mouseY)
                || onScreen(layout.scrollBar()).contains(mouseX, mouseY);
    }

    /** The page number zone, the larger part of the scroll zone (the scroll bar is the other). */
    public Rect2i scrollZoneArea() {
        return rect(layout.pageLabels());
    }

    // --- direct branches (dev harness, JEI) -------------------------------------------------------------------------

    /**
     * A ghost of {@code stack} dropped at the point: the same as a left click there with {@code stack} on the cursor.
     * Whether a cell took it (or selected the entry that already has it).
     */
    public boolean acceptGhost(double mouseX, double mouseY, ItemStack stack) {
        return ghostOn(cellAt(mouseX, mouseY), stack);
    }

    /** The Shift-click on an inventory slot: appends the slot's item as a ghost; nothing moves. */
    public boolean addFromSlot(@Nullable Slot slot) {
        if (slot == null || !slot.hasItem() || slot.index == ListDeskMenu.CLIPBOARD_SLOT)
            return false;
        return ghostOn(ADD_CELL, slot.getItem());
    }

    /**
     * The wheel over a filled cell: {@code notches} times one item, or one stack of the item when {@code byStack}.
     * Whether an amount was sent.
     */
    public boolean stepAmount(int cell, double notches, boolean byStack) {
        List<DeskLine<ItemKey>> lines = shownLines();
        if (cell < 0 || cell >= lines.size() || notches == 0)
            return false;
        ItemKey key = lines.get(cell).key();
        long steps = (long) Math.signum(notches) * Math.max(1, Math.round(Math.abs(notches)));
        long step = byStack ? key.getMaxStackSize() : 1;
        int current = amountOf(cell);
        int next = ListDeskLimits.clampAmount(current + steps * step);
        if (next == current)
            return false;
        send(ListDeskActionPayload.amount(menu.containerId, cell, key, next));
        pending = new Pending(cell, key, next, lines, clientTicks);
        return true;
    }

    // --- input ------------------------------------------------------------------------------------------------------

    /**
     * Listens for every mouse press on a screen before anything else handles it ({@link EventPriority#HIGHEST}), so a
     * click that an overlay such as JEI's search bar takes before this screen sees it still leaves the amount field.
     */
    public static void register(IEventBus bus) {
        bus.addListener(EventPriority.HIGHEST, true, ScreenEvent.MouseButtonPressed.Pre.class,
                ListDeskScreen::onMousePressed);
    }

    private static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getScreen() instanceof ListDeskScreen screen)
            screen.leaveFieldForClickAt(event.getMouseX(), event.getMouseY());
    }

    /** A click anywhere but on the amount field sends what was typed and leaves the field. */
    public void leaveFieldForClickAt(double mouseX, double mouseY) {
        if (editing && !isOverAmountField(mouseX, mouseY))
            commitField();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean overField = isOverAmountField(mouseX, mouseY);
        if (editing && !overField)
            commitField();
        Optional<ListDeskButton> pressed = buttonAt(mouseX, mouseY);
        if (pressed.isEmpty() || button != InputConstants.MOUSE_BUTTON_LEFT)
            arming.disarm();
        if (pressed.isPresent()) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT)
                press(pressed.get());
            return true;
        }
        if (overField && amountField.isVisible()) {
            // A second click moves the cursor; only the first one selects the whole text.
            if (editing)
                amountField.mouseClicked(mouseX, mouseY, button);
            else
                focusField();
            return true;
        }
        int cell = cellAt(mouseX, mouseY);
        if (cell != NO_CELL) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                if (cell >= 0)
                    send(ListDeskActionPayload.remove(menu.containerId, cell, shownLines().get(cell).key()));
                return true;
            }
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                ItemStack carried = menu.getCarried();
                if (!carried.isEmpty())
                    ghostOn(cell, carried);
                else if (cell >= 0)
                    select(cell);
                return true;
            }
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && hasShiftDown() && hoveredSlot != null
                && hoveredSlot.index != ListDeskMenu.CLIPBOARD_SLOT && hoveredSlot.hasItem()) {
            addFromSlot(hoveredSlot);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int cell = cellAt(mouseX, mouseY);
            if (cell >= 0) {
                if (cell != wheelCell || Math.signum(scrollY) != Math.signum(wheelRest))
                    wheelRest = 0;
                wheelCell = cell;
                wheelRest += scrollY;
                int whole = (int) wheelRest;
                if (whole != 0) {
                    wheelRest -= whole;
                    stepAmount(cell, whole, hasShiftDown());
                }
                return true;
            }
            if (isOverScrollZone(mouseX, mouseY)) {
                scroll -= (int) Math.signum(scrollY);
                clampScroll();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editing && amountField.isFocused()) {
            if (keyCode == InputConstants.KEY_ESCAPE) {
                discardField();
                return true;
            }
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                commitField();
                return true;
            }
            // Every other key belongs to the field, so the inventory key does not close the window.
            amountField.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        int page = ListDeskMenuLayout.VISIBLE_ROWS;
        int target = switch (keyCode) {
            case InputConstants.KEY_UP -> scroll - 1;
            case InputConstants.KEY_DOWN -> scroll + 1;
            case InputConstants.KEY_PAGEUP -> scroll - page;
            case InputConstants.KEY_PAGEDOWN -> scroll + page;
            case InputConstants.KEY_HOME -> 0;
            case InputConstants.KEY_END -> ListDeskMenuLayout.maxScroll(shownLines().size());
            default -> Integer.MIN_VALUE;
        };
        if (target != Integer.MIN_VALUE) {
            scroll = target;
            clampScroll();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (editing && amountField.isFocused()) {
            String value = amountField.getValue();
            if (ListDeskAmountInput.accepts(value, codePoint, amountField.getHighlighted().length()))
                amountField.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private void press(ListDeskButton button) {
        if (!isActive(button)) {
            arming.disarm();
            return;
        }
        ItemStack slot = slotStack();
        if (arming.isArmed(button, slot, clientTicks)) {
            arming.disarm();
            send(ListDeskActionPayload.of(menu.containerId, switch (button) {
                case LOAD -> ListDeskAction.LOAD_REPLACE;
                case WRITE -> ListDeskAction.WRITE_OVERWRITE;
                case CLEAR -> ListDeskAction.CLEAR;
            }));
            return;
        }
        if (needsConfirmation(button)) {
            arming.arm(button, slot.copy(), clientTicks);
            playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, 0.8F);
            return;
        }
        arming.disarm();
        send(ListDeskActionPayload.of(menu.containerId, button == ListDeskButton.LOAD ? ListDeskAction.LOAD
                : ListDeskAction.WRITE));
    }

    /** Whether {@code button} can do anything now: Write needs a list and a clipboard, Load a clipboard, Clear a list. */
    private boolean isActive(ListDeskButton button) {
        boolean list = !shownLines().isEmpty();
        boolean clipboard = !slotStack().isEmpty();
        return switch (button) {
            case LOAD -> clipboard;
            case WRITE -> list && clipboard;
            case CLEAR -> list;
        };
    }

    /** Whether the first click only arms: Write onto writing, Load into a list, Clear always. */
    private boolean needsConfirmation(ListDeskButton button) {
        return switch (button) {
            case LOAD -> !shownLines().isEmpty();
            case WRITE -> !ListDeskClipboard.isBlank(slotStack());
            case CLEAR -> true;
        };
    }

    /** A ghost of {@code stack} onto {@code cell}; an item the list already has only selects its entry. */
    private boolean ghostOn(int cell, ItemStack stack) {
        if (cell == NO_CELL || stack == null || stack.isEmpty())
            return false;
        // A typed amount goes first, so it lands on the entry it was typed for before that entry changes.
        if (editing)
            commitField();
        ItemKey key = ItemKey.of(stack);
        List<DeskLine<ItemKey>> lines = shownLines();
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).key().equals(key)) {
                select(index);
                localStatus = ListDeskStatus.of(ListDeskStatus.Kind.ALREADY_LISTED);
                localStatusBase = menu.shownStatus();
                return true;
            }
        }
        if (cell == ADD_CELL) {
            send(ListDeskActionPayload.add(menu.containerId, key));
            if (lines.size() < ListDeskLimits.MAX_ENTRIES)
                select(lines.size(), key);
            return true;
        }
        if (cell < 0 || cell >= lines.size())
            return false;
        send(ListDeskActionPayload.replace(menu.containerId, cell, lines.get(cell).key(), key));
        select(cell, key);
        return true;
    }

    /** Selects the shown entry at {@code index}. */
    private void select(int index) {
        select(index, shownLines().get(index).key());
    }

    /** Selects the entry of {@code key}, expected at {@code index} (or arriving there with the next push). */
    private void select(int index, ItemKey key) {
        if (editing)
            commitField();
        selected = index;
        selectedKey = key;
        selectionBase = shownLines();
        syncField();
    }

    /** Whether the line being typed for still shows the key it showed when typing started. */
    private boolean editedLineIsShown() {
        List<DeskLine<ItemKey>> lines = shownLines();
        return editKey != null && editIndex >= 0 && editIndex < lines.size()
                && lines.get(editIndex).key().equals(editKey);
    }

    private void send(ListDeskActionPayload payload) {
        localStatus = null;
        localStatusBase = null;
        PacketDistributor.sendToServer(payload);
        playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, 1.2F);
    }

    // --- the amount field -------------------------------------------------------------------------------------------

    private void focusField() {
        int index = selected();
        if (index == NO_CELL)
            return;
        editing = true;
        editIndex = index;
        editKey = shownLines().get(index).key();
        editAmount = amountOf(index);
        amountField.setValue(String.valueOf(editAmount));
        setFocused(amountField);
        amountField.setFocused(true);
        // The whole text selected: the first digit typed replaces it.
        amountField.moveCursorToEnd(false);
        amountField.setHighlightPos(0);
    }

    /** Sends what was typed (Enter or leaving the field); an empty field restores the amount. */
    private void commitField() {
        if (!editing)
            return;
        String text = amountField.getValue();
        int index = editIndex;
        ItemKey key = editKey;
        int shown = editAmount;
        leaveField();
        int amount = ListDeskAmountInput.submit(text, shown);
        if (key != null && amount != shown) {
            send(ListDeskActionPayload.amount(menu.containerId, index, key, amount));
            pending = new Pending(index, key, amount, shownLines(), clientTicks);
        }
        syncField();
    }

    /** Escape: drops what was typed. */
    private void discardField() {
        leaveField();
        syncField();
    }

    private void leaveField() {
        editing = false;
        editIndex = NO_CELL;
        editKey = null;
        amountField.setFocused(false);
        if (getFocused() == amountField)
            setFocused(null);
    }

    /** Shows the selected entry's amount in the field while nobody types into it. */
    private void syncField() {
        if (amountField == null)
            return;
        int index = selected();
        amountField.setVisible(index != NO_CELL);
        if (editing)
            return;
        String text = index == NO_CELL ? "" : String.valueOf(amountOf(index));
        if (!amountField.getValue().equals(text))
            amountField.setValue(text);
    }

    /** The amount shown for entry {@code index}: the last wheel step's while no push has come since. */
    private int amountOf(int index) {
        List<DeskLine<ItemKey>> lines = shownLines();
        DeskLine<ItemKey> line = lines.get(index);
        Pending step = pending;
        if (step != null) {
            if (step.base() != lines || clientTicks - step.tick() >= PENDING_TICKS) {
                pending = null;
            } else if (step.index() == index && step.key().equals(line.key())) {
                return step.amount();
            }
        }
        return line.amount();
    }

    // --- rendering --------------------------------------------------------------------------------------------------

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTicks, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int w = ListDeskMenuLayout.WIDTH;
        int h = layout.height();
        UIRenderHelper.drawStretched(graphics, x + 3, y + 3, w - 6, h - 6, 0, AllGuiTextures.VALUE_SETTINGS_OUTER_BG);
        AllGuiTextures.BRASS_FRAME_TL.render(graphics, x, y);
        AllGuiTextures.BRASS_FRAME_TR.render(graphics, x + w - 4, y);
        AllGuiTextures.BRASS_FRAME_BL.render(graphics, x, y + h - 4);
        AllGuiTextures.BRASS_FRAME_BR.render(graphics, x + w - 4, y + h - 4);
        UIRenderHelper.drawStretched(graphics, x, y + 4, 3, h - 8, 0, AllGuiTextures.BRASS_FRAME_LEFT);
        UIRenderHelper.drawStretched(graphics, x + w - 3, y + 4, 3, h - 8, 0, AllGuiTextures.BRASS_FRAME_RIGHT);
        UIRenderHelper.drawCropped(graphics, x + 4, y, w - 8, 3, 0, AllGuiTextures.BRASS_FRAME_TOP);
        UIRenderHelper.drawCropped(graphics, x + 4, y + h - 3, w - 8, 3, 0, AllGuiTextures.BRASS_FRAME_BOTTOM);
        for (Slot slot : menu.slots)
            AllGuiTextures.STOCK_KEEPER_REQUEST_SLOT.render(graphics, x + slot.x - 1, y + slot.y - 1);
        renderGrid(graphics, mouseX, mouseY);
        renderPageLabels(graphics);
        renderScrollBar(graphics);
        renderButtons(graphics, mouseX, mouseY);
        renderDetail(graphics);
        renderStatus(graphics);
        Box titleBox = layout.title();
        graphics.drawString(font, fitTo(title, titleBox.width()), x + titleBox.x(), y + titleBox.y(), COLOR_TITLE,
                false);
        graphics.drawString(font, playerInventoryTitle, x + layout.playerSlotsX() - 1, y + layout.playerLabelY(),
                COLOR_DIM, false);
    }

    private void renderGrid(GuiGraphics graphics, int mouseX, int mouseY) {
        List<DeskLine<ItemKey>> lines = shownLines();
        int hovered = cellAt(mouseX, mouseY);
        int rows = ListDeskMenuLayout.gridRows(lines.size());
        for (int row = 0; row < ListDeskMenuLayout.VISIBLE_ROWS; row++) {
            for (int column = 0; column < ListDeskMenuLayout.COLUMNS; column++) {
                Box cell = onScreen(layout.cell(row, column));
                int index = (scroll + row) * ListDeskMenuLayout.COLUMNS + column;
                if (scroll + row >= rows || index > lines.size() || index >= ListDeskLimits.MAX_ENTRIES) {
                    graphics.fill(cell.x() + 1, cell.y() + 1, cell.x() + cell.width() - 1,
                            cell.y() + cell.height() - 1, COLOR_CELL_EMPTY);
                    continue;
                }
                AllGuiTextures.STOCK_KEEPER_REQUEST_SLOT.render(graphics, cell.x(), cell.y());
                int shownCell = cellOfIndex(index);
                if (shownCell == ADD_CELL) {
                    String plus = "+";
                    graphics.drawString(font, plus, cell.x() + (cell.width() - font.width(plus)) / 2 + 1,
                            cell.y() + (cell.height() - font.lineHeight) / 2 + 1,
                            hovered == ADD_CELL ? COLOR_TEXT : COLOR_DIM, false);
                } else {
                    DeskLine<ItemKey> line = lines.get(index);
                    renderItem(graphics, line.key().toStack(), cell.x() + ITEM_INSET, cell.y() + ITEM_INSET);
                    renderCount(graphics, CountFormat.compact(amountOf(index)), cell.x(), cell.y());
                    if (!line.key().isPlain())
                        renderDot(graphics, cell.x(), cell.y());
                }
                if (hovered == shownCell)
                    overlay(graphics, cell, COLOR_CELL_HOVER);
                if (shownCell >= 0 && shownCell == selected())
                    outline(graphics, cell, COLOR_SELECTED);
            }
        }
    }

    private void renderItem(GuiGraphics graphics, ItemStack stack, int x, int y) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        GuiGameElement.of(stack).render(graphics);
        pose.popPose();
    }

    /** The amount, small in the cell's lower right corner, in front of the item (as in the terminal's grid). */
    private void renderCount(GuiGraphics graphics, String text, int x, int y) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 1);
        pose.scale(COUNT_SCALE, COUNT_SCALE, 1.0F);
        int right = Math.round((x + ListDeskMenuLayout.SLOT - 2) / COUNT_SCALE) - font.width(text);
        int bottom = Math.round((y + ListDeskMenuLayout.SLOT - 2) / COUNT_SCALE) - font.lineHeight;
        graphics.drawString(font, text, right, bottom, COLOR_TEXT, true);
        pose.popPose();
    }

    /** The mark of a ghost with components: only exactly that variant counts. */
    private void renderDot(GuiGraphics graphics, int x, int y) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 1);
        graphics.fill(x + 2, y + 2, x + 2 + DOT_SIZE, y + 2 + DOT_SIZE, COLOR_DOT);
        pose.popPose();
    }

    private void overlay(GuiGraphics graphics, Box box, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 2);
        graphics.fill(box.x() + 1, box.y() + 1, box.x() + box.width() - 1, box.y() + box.height() - 1, color);
        pose.popPose();
    }

    private void outline(GuiGraphics graphics, Box box, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, COUNT_SHIFT_Z + 2);
        int x0 = box.x();
        int y0 = box.y();
        int x1 = box.x() + box.width();
        int y1 = box.y() + box.height();
        graphics.fill(x0, y0, x1, y0 + 1, color);
        graphics.fill(x0, y1 - 1, x1, y1, color);
        graphics.fill(x0, y0, x0 + 1, y1, color);
        graphics.fill(x1 - 1, y0, x1, y1, color);
        pose.popPose();
    }

    /** The page number of each shown grid row, right-aligned beside it. */
    private void renderPageLabels(GuiGraphics graphics) {
        Box zone = onScreen(layout.pageLabels());
        int rows = ListDeskMenuLayout.gridRows(shownLines().size());
        for (int row = 0; row < ListDeskMenuLayout.VISIBLE_ROWS && scroll + row < rows; row++) {
            String page = String.valueOf(scroll + row + 1);
            Box cell = onScreen(layout.cell(row, 0));
            graphics.drawString(font, page, zone.x() + zone.width() - 1 - font.width(page),
                    cell.y() + (cell.height() - font.lineHeight) / 2 + 1, COLOR_DIM, false);
        }
    }

    private void renderScrollBar(GuiGraphics graphics) {
        Box bar = onScreen(layout.scrollBar());
        graphics.fill(bar.x() + 1, bar.y(), bar.x() + bar.width() - 1, bar.y() + bar.height(), COLOR_SCROLL_TRACK);
        int rows = ListDeskMenuLayout.gridRows(shownLines().size());
        int maxScroll = ListDeskMenuLayout.maxScroll(shownLines().size());
        if (maxScroll <= 0)
            return;
        int thumb = Math.max(6, bar.height() * ListDeskMenuLayout.VISIBLE_ROWS / rows);
        int top = bar.y() + (bar.height() - thumb) * scroll / maxScroll;
        graphics.fill(bar.x() + 1, top, bar.x() + bar.width() - 1, top + thumb, COLOR_SCROLL_THUMB);
    }

    private void renderButtons(GuiGraphics graphics, int mouseX, int mouseY) {
        Optional<ListDeskButton> armed = armed();
        for (ListDeskButton button : ListDeskButton.values()) {
            Box box = onScreen(layout.button(button));
            boolean active = isActive(button);
            boolean isArmed = armed.filter(b -> b == button).isPresent();
            boolean hover = box.contains(mouseX, mouseY);
            int fill = !active ? COLOR_BUTTON_OFF
                    : isArmed ? (hover ? COLOR_BUTTON_ARMED_HOVER : COLOR_BUTTON_ARMED)
                    : hover ? COLOR_BUTTON_HOVER : COLOR_BUTTON;
            graphics.fill(box.x(), box.y(), box.x() + box.width(), box.y() + box.height(), COLOR_BUTTON_EDGE);
            graphics.fill(box.x() + 1, box.y() + 1, box.x() + box.width() - 1, box.y() + box.height() - 1, fill);
            Component label = WareworksLang.translateDirect(buttonKey(button, isArmed));
            graphics.drawString(font, label, box.x() + (box.width() - font.width(label)) / 2,
                    box.y() + (box.height() - font.lineHeight) / 2 + 1, active ? COLOR_TEXT : COLOR_OFF, !isArmed
                            && active);
        }
    }

    private static String buttonKey(ListDeskButton button, boolean armed) {
        return switch (button) {
            case LOAD -> armed ? WareworksLang.LIST_DESK_LOAD_CONFIRM : WareworksLang.LIST_DESK_LOAD;
            case WRITE -> armed ? WareworksLang.LIST_DESK_WRITE_CONFIRM : WareworksLang.LIST_DESK_WRITE;
            case CLEAR -> armed ? WareworksLang.LIST_DESK_CLEAR_CONFIRM : WareworksLang.LIST_DESK_CLEAR;
        };
    }

    /** The selected entry's name, the field's box (the field draws itself) and its amount in stacks. */
    private void renderDetail(GuiGraphics graphics) {
        int index = selected();
        if (index == NO_CELL)
            return;
        DeskLine<ItemKey> line = shownLines().get(index);
        Box name = onScreen(layout.detailName());
        int textY = name.y() + (name.height() - font.lineHeight) / 2 + 1;
        graphics.drawString(font, fitTo(line.key().toStack().getHoverName(), name.width()), name.x(), textY,
                COLOR_TEXT, false);
        Box field = onScreen(layout.amountField());
        graphics.fill(field.x(), field.y(), field.x() + field.width(), field.y() + field.height(),
                amountField.isFocused() ? COLOR_TEXT : COLOR_FIELD_EDGE);
        graphics.fill(field.x() + 1, field.y() + 1, field.x() + field.width() - 1, field.y() + field.height() - 1,
                COLOR_FIELD);
        int amount = amountOf(index);
        int stackSize = Math.max(1, ListDeskClipboard.textStackSize(line.key()));
        Box stacks = onScreen(layout.detailStacks());
        graphics.drawString(font, fitTo(WareworksLang.translateDirect(WareworksLang.LIST_DESK_STACKS,
                LangNumberFormat.format(amount / stackSize), LangNumberFormat.format(amount % stackSize)),
                stacks.width()), stacks.x(), textY, COLOR_DIM, false);
    }

    private void renderStatus(GuiGraphics graphics) {
        Box box = onScreen(layout.statusLine());
        List<Component> lines = statusLines();
        int color = statusColor();
        for (int i = 0; i < lines.size() && i < 2; i++)
            graphics.drawString(font, fitTo(lines.get(i), box.width()), box.x(),
                    box.y() + i * ListDeskMenuLayout.TEXT_LINE + 1, color, false);
    }

    /** The status as shown: this screen's own "already listed" while the server's has not changed since. */
    private ListDeskStatus shownStatus() {
        ListDeskStatus server = menu.shownStatus();
        if (localStatus != null && server.equals(localStatusBase))
            return localStatus;
        localStatus = null;
        localStatusBase = null;
        return server;
    }

    /** One or two lines: the message, and for a partial or empty load the first counter that left something out. */
    private List<Component> statusLines() {
        ListDeskStatus status = shownStatus();
        List<Component> lines = new ArrayList<>();
        switch (status.kind()) {
            case NONE -> lines.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_HINT));
            case WRITTEN -> lines.add(WareworksLang.translateDirect(status.langKey(), number(status.count()),
                    number(ListDeskLimits.pages(status.count()))));
            case LOADED, LOADED_PARTLY -> lines.add(WareworksLang.translateDirect(status.langKey(),
                    number(status.count())));
            default -> lines.add(WareworksLang.translateDirect(status.langKey()));
        }
        if (status.kind() == ListDeskStatus.Kind.LOADED_PARTLY || status.kind() == ListDeskStatus.Kind.NOTHING_TO_LOAD) {
            List<Component> counters = counterSentences(status);
            if (!counters.isEmpty())
                lines.add(counters.get(0));
        }
        return lines;
    }

    private int statusColor() {
        return switch (shownStatus().kind()) {
            case NONE -> COLOR_DIM;
            case WRITTEN, LOADED, CLEARED -> COLOR_DONE;
            case LOADED_PARTLY -> COLOR_WARNING;
            default -> COLOR_REFUSED;
        };
    }

    /** Every non-zero counter of a load, as its sentence: done lines skipped, entries cut off, items too large. */
    private static List<Component> counterSentences(ListDeskStatus status) {
        List<Component> sentences = new ArrayList<>();
        if (status.skippedDone() > 0)
            sentences.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_MESSAGE_SKIPPED_DONE,
                    number(status.skippedDone())));
        if (status.cutOff() > 0)
            sentences.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_MESSAGE_CUT_OFF,
                    number(status.cutOff())));
        if (status.tooLarge() > 0)
            sentences.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_MESSAGE_TOO_LARGE,
                    number(status.tooLarge())));
        return sentences;
    }

    private static String number(long value) {
        return LangNumberFormat.format(value);
    }

    @Override
    protected void renderForeground(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        super.renderForeground(graphics, mouseX, mouseY, partialTicks);
        List<Component> tooltip = tooltipAt(mouseX, mouseY);
        if (tooltip.isEmpty())
            return;
        // Wrapped at the window's inner width (216 px), so no tooltip line is wider than the window's content.
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : tooltip)
            lines.addAll(font.split(line, ListDeskMenuLayout.TOOLTIP_WIDTH));
        graphics.renderTooltip(font, lines, mouseX, mouseY);
    }

    private List<Component> tooltipAt(int mouseX, int mouseY) {
        List<Component> tooltip = new ArrayList<>();
        int cell = cellAt(mouseX, mouseY);
        if (cell == ADD_CELL) {
            tooltip.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_ADD_CELL).copy()
                    .withStyle(ChatFormatting.GRAY));
            return tooltip;
        }
        if (cell >= 0) {
            DeskLine<ItemKey> line = shownLines().get(cell);
            ItemStack stack = line.key().toStack();
            tooltip.addAll(getTooltipFromItem(minecraft, stack));
            int amount = amountOf(cell);
            int stackSize = Math.max(1, ListDeskClipboard.textStackSize(line.key()));
            tooltip.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_CELL_AMOUNT, number(amount),
                    number(amount / stackSize), number(amount % stackSize)).copy().withStyle(ChatFormatting.AQUA));
            if (!line.key().isPlain())
                tooltip.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_CELL_EXACT).copy()
                        .withStyle(ChatFormatting.GOLD));
            tooltip.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_CELL_HINT).copy()
                    .withStyle(ChatFormatting.ITALIC, ChatFormatting.DARK_GRAY));
            return tooltip;
        }
        if (onScreen(layout.clipboardSlot()).contains(mouseX, mouseY) && slotStack().isEmpty()
                && menu.getCarried().isEmpty()) {
            tooltip.add(WareworksLang.translateDirect(WareworksLang.LIST_DESK_SLOT).copy()
                    .withStyle(ChatFormatting.GRAY));
            return tooltip;
        }
        if (onScreen(layout.statusLine()).contains(mouseX, mouseY))
            return new ArrayList<>(statusTooltip());
        return tooltip;
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    /** The cell index {@code index} of the list is drawn as: the entry, the "+" cell, or nothing. */
    private int cellOfIndex(int index) {
        int size = shownLines().size();
        if (index < size)
            return index;
        if (index == size && size < ListDeskLimits.MAX_ENTRIES)
            return ADD_CELL;
        return NO_CELL;
    }

    private ItemStack slotStack() {
        return menu.getSlot(ListDeskMenu.CLIPBOARD_SLOT).getItem();
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, ListDeskMenuLayout.maxScroll(shownLines().size())));
    }

    private Box onScreen(Box box) {
        return new Box(leftPos + box.x(), topPos + box.y(), box.width(), box.height());
    }

    private Rect2i rect(Box box) {
        return new Rect2i(leftPos + box.x(), topPos + box.y(), box.width(), box.height());
    }

    private Component fitTo(Component line, int room) {
        if (font.width(line) <= room)
            return line;
        int fits = room - font.width(CommonComponents.ELLIPSIS);
        return Component.literal(fits <= 0 ? "" : font.plainSubstrByWidth(line.getString(), fits))
                .append(CommonComponents.ELLIPSIS);
    }
}
