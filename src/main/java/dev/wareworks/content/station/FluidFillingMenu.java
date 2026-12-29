package dev.wareworks.content.station;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.gui.menu.MenuBase;

import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.network.FluidFillingRowsPayload;
import dev.wareworks.registry.WareworksMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The menu behind a fluid filling station's screen (ADR-095).
 * <p>
 * It owns three things:
 * <ul>
 * <li>the station's <b>two slots</b>, real slots on the station's own handler: the input takes only containers the
 * station accepts ({@link FluidFillingStationBlockEntity#acceptsContainer}), the output takes nothing and gives at most
 * one stack of the item's own size per click or shift-click, although it may hold more filled containers than that
 * (a trip fills up to four buckets that do not stack);</li>
 * <li>the <b>player inventory slots</b>;</li>
 * <li>the <b>throttled push</b> of the fluid rows and the status line ({@link FluidFillingRowsPayload}), only to the one
 * player who has this menu open, at most every {@value #REFRESH_INTERVAL_TICKS} ticks and only when it changed. The
 * rows cost one walk over the fluid stock's totals, never a world scan, and nothing of it runs while nobody looks.</li>
 * </ul>
 * <b>The fluid cells are not slots.</b> A click sends {@code FluidFillingSelectPayload}; {@link #submitSelect} resolves
 * it against the menu the sending player really has open, spends that menu's per-tick budget, checks the player's
 * reach and asks the station, which refuses a fluid a crane cannot carry.
 * <p>
 * Fields set while the super constructor runs must not have initializers (see {@code WarehouseTerminalMenu}).
 */
public class FluidFillingMenu extends MenuBase<FluidFillingStationBlockEntity> {
    /** How often the server pushes the rows and the status to an open screen (game ticks). */
    public static final int REFRESH_INTERVAL_TICKS = 10;
    /** Selections of one menu answered in the same tick; a player clicks at most once per tick. */
    public static final int MAX_SELECTIONS_PER_TICK = 8;
    /** Index of the input slot in {@link #slots}. */
    public static final int INPUT_SLOT = 0;
    /** Index of the output slot in {@link #slots}. */
    public static final int OUTPUT_SLOT = 1;
    private static final int STATION_SLOTS = 2;
    private static final int PLAYER_SLOTS = 36;
    private static final long NEVER = Long.MIN_VALUE;

    /** Set during the super constructor (see the class comment): no initializers here. */
    private FluidFillingLayout layout;

    // Server side only; likewise without initializers.
    private long lastPushGameTime;
    private boolean pushPending;
    private long budgetGameTime;
    private int selectionsThisTick;
    @Nullable
    private FluidFillingScreenState lastState;

    // Client side only; likewise without initializers.
    private FluidFillingScreenState shownState;

    /** Client: Registrate's menu factory, with the extra data the server wrote when the screen was opened. */
    public FluidFillingMenu(MenuType<?> type, int id, Inventory inv, RegistryFriendlyByteBuf extraData) {
        super(type, id, inv, extraData);
    }

    /** Server: built by the station's menu provider. */
    public FluidFillingMenu(MenuType<?> type, int id, Inventory inv, FluidFillingStationBlockEntity station) {
        super(type, id, inv, station);
    }

    /** Server: the menu of {@code station} for {@code inventory}'s player. */
    public static FluidFillingMenu create(int id, Inventory inventory, FluidFillingStationBlockEntity station) {
        return new FluidFillingMenu(WareworksMenuTypes.FLUID_FILLING_STATION.get(), id, inventory, station);
    }

    /**
     * Client: the station at the position the server wrote into the extra data, named by its full name so that this
     * class never loads a client class on a dedicated server.
     */
    @OnlyIn(Dist.CLIENT)
    @Override
    protected FluidFillingStationBlockEntity createOnClient(RegistryFriendlyByteBuf extraData) {
        BlockPos pos = extraData.readBlockPos();
        return dev.wareworks.client.gui.ClientFillingStations.at(pos);
    }

    @Override
    protected void initAndReadInventory(FluidFillingStationBlockEntity station) {
        layout = new FluidFillingLayout();
        lastPushGameTime = NEVER;
        pushPending = true;
        budgetGameTime = NEVER;
        selectionsThisTick = 0;
        lastState = null;
        shownState = FluidFillingScreenState.NONE;
    }

    /**
     * The station's two slots, then the player's. On the server they sit on the station's own handler; a client uses a
     * stand-in of the same shape (the menu's slot sync fills it), whose input asks the client's station which
     * containers it takes, so a click is predicted as the server answers it.
     */
    @Override
    protected void addSlots() {
        IItemHandlerModifiable handler = player != null && !player.level().isClientSide && contentHolder != null
                ? contentHolder.slots() : new ClientSlots(contentHolder);
        FluidFillingLayout.Box input = layout.inputSlot();
        FluidFillingLayout.Box output = layout.outputSlot();
        addSlot(new InputSlot(handler, input.x() + 1, input.y() + 1));
        addSlot(new OutputSlot(handler, output.x() + 1, output.y() + 1));
        addPlayerSlots(layout.playerSlotsX(), layout.playerSlotsY());
    }

    @Override
    protected void saveData(FluidFillingStationBlockEntity station) {
    }

    /** Where everything sits in the window; the same on both sides. */
    public FluidFillingLayout layout() {
        return layout;
    }

    /** The station this menu belongs to; {@code null} on a client whose block entity is not loaded. */
    @Nullable
    public FluidFillingStationBlockEntity station() {
        return contentHolder;
    }

    /** Client: the rows and the status the server last sent. */
    public FluidFillingScreenState shownState() {
        return shownState;
    }

    /** Client: the state of a {@link FluidFillingRowsPayload} for this menu. */
    public void applyState(FluidFillingScreenState state) {
        shownState = state == null ? FluidFillingScreenState.NONE : state;
    }

    /**
     * Shift-click: a filled container goes from the output into the player's inventory, one stack of its own size at a
     * time; an empty one from the input back; from the player's inventory a container the station takes goes into the
     * input slot.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size())
            return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem())
            return ItemStack.EMPTY;
        if (index < STATION_SLOTS) {
            ItemStack stack = slot.getItem();
            int max = Math.max(1, Math.min(stack.getCount(), stack.getMaxStackSize()));
            ItemStack moving = stack.copyWithCount(max);
            ItemStack before = moving.copy();
            if (!moveItemStackTo(moving, STATION_SLOTS, STATION_SLOTS + PLAYER_SLOTS, true))
                return ItemStack.EMPTY;
            int moved = before.getCount() - moving.getCount();
            if (moved <= 0)
                return ItemStack.EMPTY;
            slot.remove(moved);
            slot.setChanged();
            return before.copyWithCount(moved);
        }
        ItemStack stack = slot.getItem();
        Slot input = slots.get(INPUT_SLOT);
        if (!input.mayPlace(stack))
            return ItemStack.EMPTY;
        ItemStack before = stack.copy();
        ItemStack rest = ((SlotItemHandler) input).getItemHandler().insertItem(FluidFillingStationBlockEntity.INPUT,
                stack.copy(), false);
        if (rest.getCount() == before.getCount())
            return ItemStack.EMPTY;
        slot.set(rest);
        slot.setChanged();
        // Taking what moved, not the rest: AbstractContainerMenu repeats a shift-click while it returns a match.
        return ItemStack.EMPTY;
    }

    /**
     * A number-key swap on a station slot that holds more than one stack of its item (the output's water buckets): only
     * one stack of the item's own size goes to the hotbar, and only into an empty hotbar slot, so no oversized stack
     * ever reaches the player's inventory. Every other click is vanilla's.
     */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (clickType == ClickType.SWAP && slotId >= 0 && slotId < STATION_SLOTS) {
            ItemStack held = slots.get(slotId).getItem();
            if (held.getCount() > held.getMaxStackSize()) {
                swapOneStack(slots.get(slotId), button, player);
                return;
            }
        }
        super.clicked(slotId, button, clickType, player);
    }

    private void swapOneStack(Slot slot, int button, Player player) {
        boolean hotbar = button >= 0 && button < Inventory.getSelectionSize();
        if (!hotbar && button != Inventory.SLOT_OFFHAND)
            return;
        Inventory inventory = player.getInventory();
        if (!inventory.getItem(button).isEmpty() || !slot.mayPickup(player))
            return;
        ItemStack taken = slot.remove(slot.getItem().getMaxStackSize());
        if (taken.isEmpty())
            return;
        inventory.setItem(button, taken);
        slot.setChanged();
        slot.onTake(player, taken);
    }

    // --- the selection (server) ---------------------------------------------------------------------------------------

    /**
     * Server: the selection of a {@code FluidFillingSelectPayload}, resolved against the menu {@code player} really
     * has open. Empty (and nothing done) without a player, when the player has no filling station menu open under
     * {@code containerId}, or when this menu has already answered {@value #MAX_SELECTIONS_PER_TICK} selections in this
     * game tick. {@code false} for a player out of reach and for a fluid the station refuses.
     *
     * @param fluid the fluid to select, empty to clear the selection
     * @return whether the station's selection is now {@code fluid}
     */
    public static Optional<Boolean> submitSelect(@Nullable Player player, int containerId, Optional<FluidKey> fluid) {
        if (fluid == null)
            return Optional.empty();
        FluidFillingMenu menu = resolve(player, containerId);
        if (menu == null)
            return Optional.empty();
        FluidFillingStationBlockEntity station = menu.contentHolder;
        boolean selected = station != null && !station.isRemoved() && station.getLevel() != null
                && station.canPlayerUse(player) && station.select(fluid);
        menu.markDirty(); // also pushes back a refused selection
        return Optional.of(selected);
    }

    @Nullable
    private static FluidFillingMenu resolve(@Nullable Player player, int containerId) {
        if (player == null || player.level() == null || player.level().isClientSide)
            return null;
        if (!(player.containerMenu instanceof FluidFillingMenu menu) || menu.containerId != containerId)
            return null;
        return menu.takeBudget() ? menu : null;
    }

    private boolean takeBudget() {
        long now = gameTime();
        if (now != budgetGameTime) {
            budgetGameTime = now;
            selectionsThisTick = 0;
        }
        return ++selectionsThisTick <= MAX_SELECTIONS_PER_TICK;
    }

    /** Server: push the state with the next tick instead of waiting for the interval. */
    public void markDirty() {
        pushPending = true;
    }

    // --- sync ---------------------------------------------------------------------------------------------------------

    /**
     * Pushes the rows and the status to the player who has this menu open, at most once per game tick and at most every
     * {@value #REFRESH_INTERVAL_TICKS} ticks unless a selection marked the menu dirty; nothing while nothing changed.
     */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (layout == null || contentHolder == null || contentHolder.isRemoved())
            return;
        if (!(player instanceof ServerPlayer serverPlayer) || serverPlayer.containerMenu != this)
            return;
        Level level = contentHolder.getLevel();
        if (level == null)
            return;
        long now = level.getGameTime();
        if (now == lastPushGameTime)
            return;
        boolean due = pushPending || lastPushGameTime == NEVER || now < lastPushGameTime
                || now - lastPushGameTime >= REFRESH_INTERVAL_TICKS;
        if (!due)
            return;
        lastPushGameTime = now;
        pushPending = false;
        FluidFillingScreenState state = contentHolder.screenState();
        if (state.equals(lastState))
            return;
        lastState = state;
        PacketDistributor.sendToPlayer(serverPlayer, new FluidFillingRowsPayload(containerId, state));
    }

    /** Server: the state {@link #broadcastChanges} pushed last, {@code null} before the first (GameTests). */
    @Nullable
    public FluidFillingScreenState lastPushedState() {
        return lastState;
    }

    private long gameTime() {
        Level level = contentHolder == null ? null : contentHolder.getLevel();
        return level == null ? NEVER : level.getGameTime();
    }

    // --- slots --------------------------------------------------------------------------------------------------------

    /** The input slot: empty containers the station takes; a change in place tells the station. */
    private static final class InputSlot extends SlotItemHandler {
        InputSlot(IItemHandler handler, int x, int y) {
            super(handler, FluidFillingStationBlockEntity.INPUT, x, y);
        }

        /** A click or a drag places at most one tank item, like an insert (the vanilla paths bypass the handler). */
        @Override
        public int getMaxStackSize(ItemStack stack) {
            int max = super.getMaxStackSize(stack);
            return getItemHandler() instanceof InputLimit limit ? Math.min(max, limit.inputLimit(stack)) : max;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (getItemHandler() instanceof Touchable touchable)
                touchable.touched();
        }
    }

    /** The output slot: takes nothing, gives at most one stack of the item's own size per move. */
    private static final class OutputSlot extends SlotItemHandler {
        OutputSlot(IItemHandler handler, int x, int y) {
            super(handler, FluidFillingStationBlockEntity.OUTPUT, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (getItemHandler() instanceof Touchable touchable)
                touchable.touched();
        }
    }

    /** A handler that wants to hear about a stack changed in place (a vanilla merge grows the stack it holds). */
    interface Touchable {
        void touched();
    }

    /** A handler whose input slot holds fewer of some items than their stack size (one tank item at a time). */
    interface InputLimit {
        int inputLimit(ItemStack stack);
    }

    /** The client's stand-in for the station's slots, filled by the menu's slot sync. */
    private static final class ClientSlots extends ItemStackHandler implements InputLimit {
        @Nullable
        private final FluidFillingStationBlockEntity station;

        ClientSlots(@Nullable FluidFillingStationBlockEntity station) {
            super(STATION_SLOTS);
            this.station = station;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == FluidFillingStationBlockEntity.INPUT && (station == null || station.acceptsContainer(stack));
        }

        @Override
        public int getSlotLimit(int slot) {
            return FluidFillingStationBlockEntity.OUTPUT_LIMIT;
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return slot == FluidFillingStationBlockEntity.OUTPUT ? FluidFillingStationBlockEntity.OUTPUT_LIMIT
                    : Math.min(super.getStackLimit(slot, stack), inputLimit(stack));
        }

        @Override
        public int inputLimit(ItemStack stack) {
            return station == null ? stack.getMaxStackSize() : station.inputLimit(stack);
        }
    }
}
