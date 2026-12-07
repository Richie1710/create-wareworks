package dev.wareworks.network;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskAction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * Client → server: a click in a List Desk's screen (issue #59, spec §5.3 to §5.8): add or replace a ghost, remove a
 * line, set an amount, load, write or clear.
 * <p>
 * <b>Nothing in it is trusted, and nothing in it moves an item.</b> A ghost is only a key the server writes into the
 * desk's list; Load and Write act on the clipboard in the desk's own slot, never on anything the payload names. The
 * server resolves the payload against the menu the player really has open ({@code ListDeskMenu#submit}), bounds the
 * actions per tick, checks reach, and the desk checks index, amount, duplicates and size.
 * <p>
 * The action travels by <b>name</b> (at most {@value #MAX_ACTION_NAME} characters), so a build that does not know one
 * reads it as none. Both keys travel as a flag and an <b>optional</b> stack each: a crafted empty stack decodes to "no
 * key" instead of the {@code DecoderException} of {@code ItemStack.STREAM_CODEC}, which would disconnect the sender.
 *
 * @param containerId the menu the player has open
 * @param action      what the player asked for, empty for an action this build does not know
 * @param index       the line ({@code SET_ITEM}, {@code REMOVE}, {@code SET_AMOUNT}); ignored otherwise
 * @param key         {@code ADD_ITEM}/{@code SET_ITEM}: the new ghost; {@code REMOVE}/{@code SET_AMOUNT}: the key the
 *                    screen showed at {@code index}; empty otherwise
 * @param seen        {@code SET_ITEM}: the key the screen showed at {@code index}, so a replace aimed at a line that has
 *                    moved is refused; empty otherwise
 * @param amount      {@code SET_AMOUNT}: the new amount, clamped by the server; ignored otherwise
 */
public record ListDeskActionPayload(int containerId, Optional<ListDeskAction> action, int index, Optional<ItemKey> key,
                                    Optional<ItemKey> seen, long amount) implements CustomPacketPayload {
    /** Longest action name a payload may claim. */
    private static final int MAX_ACTION_NAME = 24;

    public static final CustomPacketPayload.Type<ListDeskActionPayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("list_desk_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ListDeskActionPayload> STREAM_CODEC =
            CustomPacketPayload.codec(ListDeskActionPayload::write, ListDeskActionPayload::new);

    public ListDeskActionPayload {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(seen, "seen");
    }

    /** An action about the whole desk (Load, Write, Clear and their confirmed forms). */
    public static ListDeskActionPayload of(int containerId, ListDeskAction action) {
        return new ListDeskActionPayload(containerId, Optional.of(action), 0, Optional.empty(), Optional.empty(), 0L);
    }

    /** {@code ADD_ITEM}: {@code key} is the new ghost, appended at the end. */
    public static ListDeskActionPayload add(int containerId, ItemKey key) {
        return new ListDeskActionPayload(containerId, Optional.of(ListDeskAction.ADD_ITEM), 0,
                Optional.of(Objects.requireNonNull(key, "key")), Optional.empty(), 0L);
    }

    /** {@code SET_ITEM}: {@code key} replaces the line at {@code index}, which the screen showed as {@code seen}. */
    public static ListDeskActionPayload replace(int containerId, int index, ItemKey seen, ItemKey key) {
        return new ListDeskActionPayload(containerId, Optional.of(ListDeskAction.SET_ITEM), index,
                Optional.of(Objects.requireNonNull(key, "key")), Optional.of(Objects.requireNonNull(seen, "seen")), 0L);
    }

    /** Removes the line at {@code index}, which the screen showed as {@code seen}. */
    public static ListDeskActionPayload remove(int containerId, int index, ItemKey seen) {
        return new ListDeskActionPayload(containerId, Optional.of(ListDeskAction.REMOVE), index,
                Optional.of(Objects.requireNonNull(seen, "seen")), Optional.empty(), 0L);
    }

    /** Sets the amount of the line at {@code index}, which the screen showed as {@code seen}. */
    public static ListDeskActionPayload amount(int containerId, int index, ItemKey seen, long amount) {
        return new ListDeskActionPayload(containerId, Optional.of(ListDeskAction.SET_AMOUNT), index,
                Optional.of(Objects.requireNonNull(seen, "seen")), Optional.empty(), amount);
    }

    private ListDeskActionPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readVarInt(), ListDeskAction.byName(buffer.readUtf(MAX_ACTION_NAME)), buffer.readVarInt(),
                readKey(buffer), readKey(buffer), buffer.readVarLong());
    }

    private static Optional<ItemKey> readKey(RegistryFriendlyByteBuf buffer) {
        if (!buffer.readBoolean())
            return Optional.empty();
        return ItemKey.fromStack(ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeUtf(action.map(ListDeskAction::name).orElse(""), MAX_ACTION_NAME);
        buffer.writeVarInt(index);
        writeKey(buffer, key);
        writeKey(buffer, seen);
        buffer.writeVarLong(amount);
    }

    private static void writeKey(RegistryFriendlyByteBuf buffer, Optional<ItemKey> key) {
        buffer.writeBoolean(key.isPresent());
        key.ifPresent(value -> ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.toStack()));
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
