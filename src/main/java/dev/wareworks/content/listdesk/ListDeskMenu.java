package dev.wareworks.content.listdesk;

import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.gui.menu.MenuBase;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.DeskSync;
import dev.wareworks.core.listdesk.ListDeskLimits;
import dev.wareworks.network.ListDeskStatePayload;
import dev.wareworks.registry.WareworksMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The menu behind a List Desk's screen (issue #59, spec §5.2 to §5.8), after the optimizer's ({@code OptimizerMenu}).
 * <p>
 * It owns three things:
 * <ul>
 * <li>slot 0, the desk's <b>clipboard slot</b> (a real slot, synced to the one player looking by vanilla's slot sync),
 * and the <b>player inventory slots</b>;</li>
 * <li>the <b>actions</b> of {@code ListDeskActionPayload}: {@link #submit} resolves a payload against the menu the
 * sending player really has open, spends that menu's budget of {@value ListDeskLimits#MAX_ACTIONS_PER_TICK} actions per
 * game tick, checks the player's reach and then asks the desk. The client only ever asks; the list lives in the block
 * entity, so no click can create, consume or move an item;</li>
 * <li>the <b>push</b> of the list to this menu's player ({@link ListDeskStatePayload}): on the first push the whole
 * list ({@link DeskSync#full}), after that only from the first changed line on, whenever the desk's revision moved
 * (also by another player's edit), at most once per game tick. The status of this menu's own last action rides on
 * every push, and only on this menu's: another player's screen gets the lines, never this player's message.</li>
 * </ul>
 * Fields set while the super constructor runs must not have initializers (see {@code WarehouseTerminalMenu}).
 */
public class ListDeskMenu extends MenuBase<ListDeskBlockEntity> {
    /** Index of the clipboard slot in {@link #slots}. */
    public static final int CLIPBOARD_SLOT = 0;
    private static final int PLAYER_SLOTS = 36;
    private static final long NEVER = Long.MIN_VALUE;

    /** Set during the super constructor (see the class comment): no initializers here. */
    private ListDeskMenuLayout layout;

    // Server side only; likewise without initializers.
    private long budgetGameTime;
    private int actionsThisTick;
    private long lastPushGameTime;
    /** The game tick of this menu's last load, write or clear that changed the list or the clipboard. */
    private long heavyGameTime;
    private ListDeskStatus status;
    /** Grows with every answered action, so a repeated message is pushed again. */
    private int statusSerial;
    private int sentStatusSerial;
    @Nullable
    private List<DeskLine<ItemKey>> lastSent;
    private int lastRevision;

    // Client side only; likewise without initializers.
    private List<DeskLine<ItemKey>> shownLines;
    private ListDeskStatus shownStatus;

    /** Client: Registrate's menu factory, with the extra data the server wrote when the screen was opened. */
    public ListDeskMenu(MenuType<?> type, int id, Inventory inv, RegistryFriendlyByteBuf extraData) {
        super(type, id, inv, extraData);
    }

    /** Server: built by the desk's menu provider. */
    public ListDeskMenu(MenuType<?> type, int id, Inventory inv, ListDeskBlockEntity desk) {
        super(type, id, inv, desk);
    }

    /** Server: the menu of {@code desk} for {@code inventory}'s player. */
    public static ListDeskMenu create(int id, Inventory inventory, ListDeskBlockEntity desk) {
        return new ListDeskMenu(WareworksMenuTypes.LIST_DESK.get(), id, inventory, desk);
    }

    /**
     * Client: the desk at the position the server wrote into the extra data, named by its full name so that this class
     * never loads a client class on a dedicated server.
     */
    @OnlyIn(Dist.CLIENT)
    @Override
    protected ListDeskBlockEntity createOnClient(RegistryFriendlyByteBuf extraData) {
        BlockPos pos = extraData.readBlockPos();
        return dev.wareworks.client.gui.ClientListDesks.at(pos);
    }

    @Override
    protected void initAndReadInventory(ListDeskBlockEntity desk) {
        layout = new ListDeskMenuLayout();
        budgetGameTime = NEVER;
        actionsThisTick = 0;
        lastPushGameTime = NEVER;
        heavyGameTime = NEVER;
        status = ListDeskStatus.NONE;
        statusSerial = 0;
        sentStatusSerial = 0;
        lastSent = null;
        lastRevision = 0;
        shownLines = List.of();
        shownStatus = ListDeskStatus.NONE;
    }

    @Override
    protected void addSlots() {
        IItemHandlerModifiable handler = contentHolder != null ? contentHolder.clipboardSlot() : new ItemStackHandler(1);
        ListDeskMenuLayout.Box cell = layout.clipboardSlot();
        addSlot(new SlotItemHandler(handler, ListDeskBlockEntity.CLIPBOARD_SLOT, cell.x() + 1, cell.y() + 1));
        addPlayerSlots(layout.playerSlotsX(), layout.playerSlotsY());
    }

    @Override
    protected void saveData(ListDeskBlockEntity desk) {
    }

    /** Where everything sits in the window; the same on both sides. */
    public ListDeskMenuLayout layout() {
        return layout;
    }

    /** The desk this menu belongs to; {@code null} on a client whose block entity is not loaded. */
    @Nullable
    public ListDeskBlockEntity desk() {
        return contentHolder;
    }

    /**
     * Shift-click: the clipboard goes from its slot into the player's inventory; from a player slot nothing moves (the
     * screen turns that click into a ghost).
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index != CLIPBOARD_SLOT)
            return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem())
            return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (!moveItemStackTo(stack, CLIPBOARD_SLOT + 1, CLIPBOARD_SLOT + 1 + PLAYER_SLOTS, true))
            return ItemStack.EMPTY;
        if (stack.isEmpty())
            slot.setByPlayer(ItemStack.EMPTY);
        else
            slot.setChanged();
        return before;
    }

    // --- actions (server) ------------------------------------------------------------------------------------------

    /**
     * Server: the action of a {@code ListDeskActionPayload}, resolved against the menu {@code player} really has open.
     * Empty (nothing done) when there is no player, the player has no desk menu open under {@code containerId}, or this
     * menu has already answered {@value ListDeskLimits#MAX_ACTIONS_PER_TICK} actions in this game tick, or the action
     * is a load, write or clear less than {@value ListDeskLimits#HEAVY_ACTION_COOLDOWN_TICKS} game ticks after the
     * last load, write or clear of this menu that changed the list or the clipboard (each such change can make every
     * open screen be sent the whole list or the clipboard). A player out of reach is answered with {@code false}.
     *
     * @param index  the line for {@code SET_ITEM}, {@code REMOVE} and {@code SET_AMOUNT}
     * @param key    {@code ADD_ITEM}, {@code SET_ITEM}: the new ghost; {@code REMOVE}, {@code SET_AMOUNT}: the key the
     *               screen showed at {@code index} (an edit on a line that moved is refused); else ignored
     * @param seen   {@code SET_ITEM}: the key the screen showed at {@code index} (a replace on a line that moved, or
     *               one without it, is refused); else ignored
     * @param amount {@code SET_AMOUNT}: the new amount, clamped by the desk
     * @return whether the list or the clipboard changed
     */
    public static Optional<Boolean> submit(@Nullable Player player, int containerId, ListDeskAction action, int index,
            Optional<ItemKey> key, Optional<ItemKey> seen, long amount) {
        if (action == null || key == null || seen == null)
            return Optional.empty();
        ListDeskMenu menu = resolve(player, containerId);
        if (menu == null || menu.coolingDown(action))
            return Optional.empty();
        boolean changed = menu.act(player, action, index, key, seen, amount);
        if (changed && isHeavy(action))
            menu.heavyGameTime = menu.gameTime();
        return Optional.of(changed);
    }

    /** {@link #submit(Player, int, ListDeskAction, int, Optional, Optional, long)} without a seen key. */
    public static Optional<Boolean> submit(@Nullable Player player, int containerId, ListDeskAction action, int index,
            Optional<ItemKey> key, long amount) {
        return submit(player, containerId, action, index, key, Optional.empty(), amount);
    }

    /** The menu {@code player} really has open, if it is a desk menu with that id and still has budget. */
    @Nullable
    private static ListDeskMenu resolve(@Nullable Player player, int containerId) {
        if (player == null || player.level() == null || player.level().isClientSide)
            return null;
        if (!(player.containerMenu instanceof ListDeskMenu menu) || menu.containerId != containerId)
            return null;
        return menu.takeBudget() ? menu : null;
    }

    private boolean act(Player player, ListDeskAction action, int index, Optional<ItemKey> key,
            Optional<ItemKey> seen, long amount) {
        ListDeskBlockEntity desk = contentHolder;
        if (desk == null || desk.isRemoved() || desk.getLevel() == null || !desk.canPlayerUse(player))
            return false;
        int revision = desk.revision();
        ItemStack clipboardBefore = desk.clipboard();
        ListDeskStatus answer = switch (action) {
            case ADD_ITEM, SET_ITEM, REMOVE, SET_AMOUNT -> desk.edit(action, index, key, seen, amount);
            case LOAD -> desk.load(false);
            case LOAD_REPLACE -> desk.load(true);
            case WRITE -> desk.write(false);
            case WRITE_OVERWRITE -> desk.write(true);
            case CLEAR -> desk.clear();
        };
        say(answer);
        return desk.revision() != revision || desk.clipboard() != clipboardBefore;
    }

    /** Keeps {@code next} as this menu's status, to go out with its next push. */
    private void say(ListDeskStatus next) {
        status = next;
        statusSerial++;
    }

    /** Load, write and clear: the actions that can change the whole list or the clipboard at once. */
    private static boolean isHeavy(ListDeskAction action) {
        return switch (action) {
            case LOAD, LOAD_REPLACE, WRITE, WRITE_OVERWRITE, CLEAR -> true;
            case ADD_ITEM, SET_ITEM, REMOVE, SET_AMOUNT -> false;
        };
    }

    /** Whether {@code action} is a load, write or clear within the cooldown of this menu's last one that changed. */
    private boolean coolingDown(ListDeskAction action) {
        return isHeavy(action) && heavyGameTime != NEVER
                && gameTime() - heavyGameTime < ListDeskLimits.HEAVY_ACTION_COOLDOWN_TICKS;
    }

    private boolean takeBudget() {
        long now = gameTime();
        if (now != budgetGameTime) {
            budgetGameTime = now;
            actionsThisTick = 0;
        }
        return ++actionsThisTick <= ListDeskLimits.MAX_ACTIONS_PER_TICK;
    }

    /** Server: the status of this menu's last action, which its pushes carry; {@link ListDeskStatus#NONE} at first. */
    public ListDeskStatus status() {
        return status;
    }

    // --- sync (server) ---------------------------------------------------------------------------------------------

    /**
     * Server: what this menu's screen has to be sent now, and marks it as sent. The first call is the whole list
     * ({@link DeskSync#full}); later calls are the change since the last one when the desk's revision moved, and one
     * chunk without lines when only this menu's status is new. Empty when there is nothing to send.
     */
    public List<DeskSync.Chunk<DeskLine<ItemKey>>> takeChanges() {
        ListDeskBlockEntity desk = contentHolder;
        if (desk == null)
            return List.of();
        List<DeskLine<ItemKey>> now = desk.list().lines();
        List<DeskSync.Chunk<DeskLine<ItemKey>>> chunks;
        if (lastSent == null) {
            chunks = DeskSync.full(now, ListDeskLimits.SYNC_CHUNK);
        } else if (desk.revision() != lastRevision) {
            chunks = DeskSync.changes(lastSent, now, ListDeskLimits.SYNC_CHUNK);
        } else {
            chunks = List.of();
        }
        if (chunks.isEmpty() && statusSerial != sentStatusSerial)
            chunks = List.of(new DeskSync.Chunk<>(now.size(), now.size(), List.of()));
        lastSent = now;
        lastRevision = desk.revision();
        sentStatusSerial = statusSerial;
        return chunks;
    }

    /**
     * Sends {@link #takeChanges} to the player who has this menu open, at most once per game tick; the status rides on
     * every chunk. Nothing is sent while the player looks at another menu or the desk is gone.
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
        lastPushGameTime = now;
        List<DeskSync.Chunk<DeskLine<ItemKey>>> chunks = takeChanges();
        for (DeskSync.Chunk<DeskLine<ItemKey>> chunk : chunks)
            PacketDistributor.sendToPlayer(serverPlayer, new ListDeskStatePayload(containerId, chunk.size(),
                    chunk.first(), chunk.lines(), status));
    }

    private long gameTime() {
        Level level = contentHolder == null ? null : contentHolder.getLevel();
        return level == null ? NEVER : level.getGameTime();
    }

    // --- client ----------------------------------------------------------------------------------------------------

    /** Client: the lines the server last sent. */
    public List<DeskLine<ItemKey>> shownLines() {
        return shownLines;
    }

    /** Client: the status of this player's last action, as the server last sent it. */
    public ListDeskStatus shownStatus() {
        return shownStatus;
    }

    /**
     * Client: applies one pushed chunk. The server's first push to a menu is the whole list and later chunks arrive in
     * order on the same connection, so every chunk fits; one that does not (it starts past the end of what is shown) is
     * dropped instead of thrown, so nothing escapes the network handler. The status is taken either way.
     */
    public void applyState(ListDeskStatePayload payload) {
        try {
            shownLines = DeskSync.apply(shownLines,
                    new DeskSync.Chunk<>(payload.size(), payload.first(), payload.lines()));
        } catch (IllegalArgumentException e) {
            Wareworks.LOGGER.debug("Dropped a list desk chunk that does not fit the shown list: {}", e.getMessage());
        }
        shownStatus = payload.status();
    }
}
