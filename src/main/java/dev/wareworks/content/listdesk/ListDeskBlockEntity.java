package dev.wareworks.content.listdesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ClipboardList;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.DeskList;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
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
 * <b>Measuring.</b> The list's byte budget measures each ghost encoded for the network. {@link #read} runs inside
 * {@code BlockEntity#loadStatic} before the level is set, so the measure uses the level's registries when there is a
 * level, else the registries {@link #read} was handed when they are a {@link RegistryAccess}, else it answers 0
 * (unmeasured) rather than failing.
 * <p>
 * No behaviours, no ticker and no item capability.
 */
public class ListDeskBlockEntity extends SmartBlockEntity implements Clearable {
    /** NBT key of the list: a list of {@code {Item: <ItemKey>, Amount: int}} in order. */
    public static final String LINES_TAG = "Lines";
    /** NBT key of the clipboard slot ({@code ItemStackHandler#serializeNBT}); written by full saves only. */
    public static final String CLIPBOARD_TAG = "Clipboard";
    private static final String ITEM_TAG = "Item";
    private static final String AMOUNT_TAG = "Amount";
    private static final int CLIPBOARD_SLOT = 0;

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

    /**
     * Opens the desk's screen for {@code player}. A placeholder until the menu exists; it opens nothing yet.
     *
     * @return whether a screen was opened
     */
    public boolean openScreen(ServerPlayer player) {
        Objects.requireNonNull(player, "player");
        return false;
    }

    /**
     * Whether {@code player} may use this desk, by the rule vanilla containers use
     * ({@code Container#stillValidBlockEntity}): a broken, replaced or unloaded desk, or one out of reach, closes its
     * screen. Never throws.
     */
    public boolean canPlayerUse(Player player) {
        Objects.requireNonNull(player, "player");
        return !isRemoved() && Container.stillValidBlockEntity(this, player);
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

    /** The ghost's encoded size, measured with whichever registries are at hand; 0 if none are. Never throws. */
    private int bytesOf(ItemKey key) {
        RegistryAccess registries = level != null ? level.registryAccess() : readRegistries;
        return registries == null ? 0 : encodedBytes(key, registries);
    }

    /** {@code key} encoded as the network sends it, in bytes; -1 if it cannot be encoded. Never throws. */
    private static int encodedBytes(ItemKey key, RegistryAccess registries) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ItemKey.STREAM_CODEC.encode(buffer, key);
            return buffer.readableBytes();
        } catch (RuntimeException e) {
            Wareworks.LOGGER.warn("Could not measure a ghost for a list desk", e);
            return -1;
        } finally {
            buffer.release();
        }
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
