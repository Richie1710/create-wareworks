package dev.wareworks.content.listdesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.utility.IInteractionChecker;

import dev.wareworks.content.item.ClipboardList;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.DeskList;
import dev.wareworks.core.listdesk.DeskLoad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * The List Desk's state (issue #59, spec §5.8, §5.9): the list of ghosts with their amounts, and one slot for the
 * Create clipboard the list is written onto.
 * <p>
 * <b>Saving.</b> A save writes the list ({@value #LINES_TAG}, in order, each line {@code {Item, Amount}}) and the slot
 * ({@value #CLIPBOARD_TAG}), both always, even empty. A schematic ({@link #writeSafe}) carries the list, only when it is
 * not empty, and never the clipboard; a tag without {@value #CLIPBOARD_TAG} is therefore a schematic print, which leaves
 * the clipboard of a desk that is already standing alone. A client packet carries neither: a screen gets the list
 * through its own menu, and the clipboard through the slot sync to the one player looking.
 * <p>
 * <b>Dropping.</b> The clipboard drops only in {@link #destroy()} (a real break, also a sneaking wrench); the list is
 * lost, since the loot table is the plain block. {@link #clearContent()} empties the slot without a drop.
 * <p>
 * <b>Measuring.</b> The list's byte budget measures what each ghost costs a client's NBT read
 * ({@link ListDeskClipboard#ghostNbtBytes}). {@link #read} runs inside
 * {@code BlockEntity#loadStatic} before the level is set, so the measure uses the level's registries when there is a
 * level, else the registries {@link #read} was handed when they are a {@link RegistryAccess}, else it answers 0
 * (unmeasured) rather than failing.
 * <p>
 * <b>Actions.</b> {@link #edit}, {@link #write}, {@link #load} and {@link #clear} are what the screen's menu asks for
 * ({@code ListDeskMenu#submit}, which has already checked the player); each answers with the screen's status. Only
 * {@link #write} changes the clipboard, and only {@link #load} reads it, always the stack in the desk's own slot.
 * <p>
 * No behaviours, no ticker and no item capability.
 */
public class ListDeskBlockEntity extends SmartBlockEntity implements Clearable, IInteractionChecker {
    /** NBT key of the list: a list of {@code {Item: <ItemKey>, Amount: int}} in order. */
    public static final String LINES_TAG = "Lines";
    /** NBT key of the clipboard slot ({@code ItemStackHandler#serializeNBT}); written by full saves only. */
    public static final String CLIPBOARD_TAG = "Clipboard";
    private static final String ITEM_TAG = "Item";
    private static final String AMOUNT_TAG = "Amount";
    /** The clipboard slot's index in {@link #clipboardSlot()}. */
    public static final int CLIPBOARD_SLOT = 0;
    private static final float WRITE_VOLUME = 0.5F;

    private final DeskList<ItemKey> list = new DeskList<>(this::bytesOf);
    private final ClipboardSlot clipboardSlot = new ClipboardSlot();
    /** The registries {@link #read} was handed, while it runs and only if they are a {@link RegistryAccess}. */
    @Nullable
    private RegistryAccess readRegistries;

    public ListDeskBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** No behaviours: the desk is operated through its screen and has no ticker. */
    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    /** The desk's list, edited in place. */
    public DeskList<ItemKey> list() {
        return list;
    }

    /** The clipboard slot: one Create clipboard at most, nothing else. */
    public IItemHandlerModifiable clipboardSlot() {
        return clipboardSlot;
    }

    /** The clipboard in the slot, or the empty stack. */
    public ItemStack clipboard() {
        return clipboardSlot.getStackInSlot(CLIPBOARD_SLOT);
    }

    /** Grows with every change of the list; an open screen compares it to know whether it has to be told. */
    public int revision() {
        return list.revision();
    }

    /**
     * Opens the desk's screen for {@code player} (server only), with the desk's position as the menu's extra data.
     *
     * @return whether a screen was opened
     */
    public boolean openScreen(ServerPlayer player) {
        Objects.requireNonNull(player, "player");
        if (level == null || level.isClientSide || isRemoved())
            return false;
        return player.openMenu(new SimpleMenuProvider((id, inventory, owner) -> ListDeskMenu.create(id, inventory, this),
                getBlockState().getBlock().getName()), extra -> extra.writeBlockPos(worldPosition)).isPresent();
    }

    /**
     * Whether {@code player} may use this desk, by the rule vanilla containers use
     * ({@code Container#stillValidBlockEntity}): a broken, replaced or unloaded desk, or one out of reach, closes its
     * screen (Create's {@code MenuBase#stillValid} asks it every tick). Never throws.
     */
    @Override
    public boolean canPlayerUse(Player player) {
        Objects.requireNonNull(player, "player");
        return !isRemoved() && Container.stillValidBlockEntity(this, player);
    }

    // --- actions -------------------------------------------------------------------------------------------------

    /**
     * One edit of a line (spec §5.3, §5.4): {@code ADD_ITEM} and {@code SET_ITEM} take the new ghost in {@code key};
     * {@code REMOVE} and {@code SET_AMOUNT} take the key the screen showed at {@code index} in {@code key},
     * {@code SET_ITEM} takes it in {@code seen}, and each is refused when another key sits there now. A refusal the player should read (already listed, full, too large) comes back as its status;
     * a quiet refusal (no key, no such line, a line that moved, nothing to change) as {@link ListDeskStatus#NONE}.
     *
     * @throws IllegalArgumentException for an action that is not a line edit
     */
    public ListDeskStatus edit(ListDeskAction action, int index, Optional<ItemKey> key, Optional<ItemKey> seen,
            long amount) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(seen, "seen");
        boolean lineEdit = switch (action) {
            case ADD_ITEM, SET_ITEM, REMOVE, SET_AMOUNT -> true;
            default -> false;
        };
        if (!lineEdit)
            throw new IllegalArgumentException("not a line edit: " + action);
        if (key.isEmpty() || action == ListDeskAction.SET_ITEM && seen.isEmpty())
            return ListDeskStatus.NONE;
        ItemKey ghost = key.get();
        DeskList.Edit result = switch (action) {
            case ADD_ITEM -> list.add(ghost);
            case SET_ITEM -> list.set(index, seen.get(), ghost);
            case REMOVE -> list.remove(index, ghost);
            default -> list.setAmount(index, ghost, amount);
        };
        if (result == DeskList.Edit.CHANGED)
            setChanged();
        return switch (result) {
            case ALREADY_LISTED -> ListDeskStatus.of(ListDeskStatus.Kind.ALREADY_LISTED);
            case FULL -> ListDeskStatus.of(ListDeskStatus.Kind.FULL);
            case GHOST_TOO_LARGE -> ListDeskStatus.of(ListDeskStatus.Kind.GHOST_TOO_LARGE);
            case LIST_TOO_LARGE -> ListDeskStatus.of(ListDeskStatus.Kind.LIST_TOO_LARGE);
            case CHANGED, UNCHANGED, NO_SUCH_LINE, STALE -> ListDeskStatus.NONE;
        };
    }

    /**
     * Writes the list onto the clipboard in the slot (spec §5.5): only onto Create's Clipboard, never an empty list,
     * and onto a clipboard that carries writing only when {@code overwrite} (the confirmed Write).
     */
    public ListDeskStatus write(boolean overwrite) {
        ItemStack clipboard = clipboard();
        if (clipboard.isEmpty())
            return ListDeskStatus.of(ListDeskStatus.Kind.NO_CLIPBOARD);
        if (!ListDeskClipboard.isWritable(clipboard))
            return ListDeskStatus.of(ListDeskStatus.Kind.NOT_CREATE_CLIPBOARD);
        if (list.isEmpty())
            return ListDeskStatus.of(ListDeskStatus.Kind.LIST_EMPTY);
        if (!overwrite && !ListDeskClipboard.isBlank(clipboard))
            return ListDeskStatus.of(ListDeskStatus.Kind.NOT_BLANK);
        clipboardSlot.setStackInSlot(CLIPBOARD_SLOT, ListDeskClipboard.written(clipboard, list.lines()));
        if (level != null && !level.isClientSide)
            level.playSound(null, worldPosition, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, WRITE_VOLUME, 1.0F);
        return new ListDeskStatus(ListDeskStatus.Kind.WRITTEN, list.size(), 0, 0, 0);
    }

    /**
     * Reads the clipboard in the slot into the list (spec §5.6), replacing it; a desk with a list only when
     * {@code replace} (the confirmed Load). The clipboard is never changed.
     */
    public ListDeskStatus load(boolean replace) {
        ItemStack clipboard = clipboard();
        if (clipboard.isEmpty())
            return ListDeskStatus.of(ListDeskStatus.Kind.NO_CLIPBOARD);
        if (!replace && !list.isEmpty())
            return ListDeskStatus.of(ListDeskStatus.Kind.DESK_NOT_EMPTY);
        DeskLoad.Report<ItemKey> report = DeskLoad.read(ClipboardList.read(clipboard), this::bytesOf);
        if (report.lines().isEmpty())
            return new ListDeskStatus(ListDeskStatus.Kind.NOTHING_TO_LOAD, 0, report.skippedDone(), report.cutOff(),
                    report.tooLarge());
        list.replace(report.lines());
        setChanged();
        boolean partly = report.skippedDone() > 0 || report.cutOff() > 0 || report.tooLarge() > 0;
        return new ListDeskStatus(partly ? ListDeskStatus.Kind.LOADED_PARTLY : ListDeskStatus.Kind.LOADED,
                list.size(), report.skippedDone(), report.cutOff(), report.tooLarge());
    }

    /** Empties the whole list (spec §5.7); an empty list says so. */
    public ListDeskStatus clear() {
        if (!list.clear())
            return ListDeskStatus.of(ListDeskStatus.Kind.LIST_EMPTY);
        setChanged();
        return ListDeskStatus.of(ListDeskStatus.Kind.CLEARED);
    }

    // --- dropping ------------------------------------------------------------------------------------------------

    /** Real break (server): the clipboard drops; the list is lost with the block. */
    @Override
    public void destroy() {
        super.destroy();
        if (level == null || level.isClientSide)
            return;
        ItemStack clipboard = clipboardSlot.getStackInSlot(CLIPBOARD_SLOT);
        clipboardSlot.setStackInSlot(CLIPBOARD_SLOT, ItemStack.EMPTY);
        if (!clipboard.isEmpty())
            Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                    clipboard);
    }

    /** {@link Clearable}: commands and structure placement empty the slot, without a drop. The list stays. */
    @Override
    public void clearContent() {
        clipboardSlot.setStackInSlot(CLIPBOARD_SLOT, ItemStack.EMPTY);
    }

    // --- persistence ---------------------------------------------------------------------------------------------

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket)
            return;
        tag.put(LINES_TAG, saveLines(registries));
        tag.put(CLIPBOARD_TAG, clipboardSlot.serializeNBT(registries));
    }

    /** A schematic carries the list, when there is one, and never the clipboard. */
    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        if (!list.isEmpty())
            tag.put(LINES_TAG, saveLines(registries));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket)
            return;
        if (tag.contains(LINES_TAG, Tag.TAG_LIST)) {
            readRegistries = registries instanceof RegistryAccess access ? access : null;
            try {
                list.replace(loadLines(tag.getList(LINES_TAG, Tag.TAG_COMPOUND), registries));
            } finally {
                readRegistries = null;
            }
        }
        // Only a full save writes the slot. A tag without it is a schematic print over a standing desk, whose
        // clipboard stays where it is.
        if (tag.contains(CLIPBOARD_TAG, Tag.TAG_COMPOUND))
            clipboardSlot.deserializeNBT(registries, tag.getCompound(CLIPBOARD_TAG));
    }

    private ListTag saveLines(HolderLookup.Provider registries) {
        ListTag lines = new ListTag();
        for (DeskLine<ItemKey> line : list.lines()) {
            CompoundTag entry = new CompoundTag();
            line.key().saveTo(entry, ITEM_TAG, registries);
            if (!entry.contains(ITEM_TAG))
                continue;
            entry.putInt(AMOUNT_TAG, line.amount());
            lines.add(entry);
        }
        return lines;
    }

    /** The saved lines in order; an entry whose item no longer exists drops out ({@link ItemKey#load}). */
    private static List<DeskLine<ItemKey>> loadLines(ListTag tag, HolderLookup.Provider registries) {
        List<DeskLine<ItemKey>> lines = new ArrayList<>();
        for (int i = 0; i < tag.size(); i++) {
            CompoundTag entry = tag.getCompound(i);
            ItemKey.loadFrom(entry, ITEM_TAG, registries)
                    .ifPresent(key -> lines.add(new DeskLine<>(key, entry.getInt(AMOUNT_TAG))));
        }
        return lines;
    }

    // --- measuring -----------------------------------------------------------------------------------------------

    /** The ghost's NBT cost, measured with whichever registries are at hand; 0 if none are. Never throws. */
    private int bytesOf(ItemKey key) {
        RegistryAccess registries = level != null ? level.registryAccess() : readRegistries;
        return registries == null ? 0 : ListDeskClipboard.ghostNbtBytes(key, registries);
    }

    /** One clipboard and nothing else; every change marks the desk for saving. */
    private final class ClipboardSlot extends ItemStackHandler {
        private ClipboardSlot() {
            super(1);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return ClipboardList.isClipboard(stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    }
}
