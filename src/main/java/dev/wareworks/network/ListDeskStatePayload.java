package dev.wareworks.network;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.listdesk.ListDeskStatus;
import dev.wareworks.core.listdesk.DeskLine;
import dev.wareworks.core.listdesk.ListDeskLimits;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: one chunk of a List Desk's list for the one player who has its screen open (issue #59, spec §5.8),
 * and the status of that player's last action.
 * <p>
 * On opening the menu sends the whole list in chunks of {@value ListDeskLimits#SYNC_CHUNK}, after that only from the
 * first changed line on ({@code DeskSync}); a chunk without lines tells the new size or only a new status. Decoding
 * refuses a chunk past the desk's bounds ({@value ListDeskLimits#MAX_ENTRIES} lines, {@value ListDeskLimits#SYNC_CHUNK}
 * per chunk). The status kind travels by name; a name this build does not know reads as none.
 *
 * @param containerId the menu the chunk is for
 * @param size        the list's whole size after this change
 * @param first       the index of the first line in {@code lines}
 * @param lines       the lines from {@code first} on
 * @param status      the status of this player's last action
 */
public record ListDeskStatePayload(int containerId, int size, int first, List<DeskLine<ItemKey>> lines,
                                   ListDeskStatus status) implements CustomPacketPayload {
    private static final int MAX_KIND_NAME = 32;

    public static final CustomPacketPayload.Type<ListDeskStatePayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("list_desk_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ListDeskStatePayload> STREAM_CODEC =
            CustomPacketPayload.codec(ListDeskStatePayload::write, ListDeskStatePayload::read);

    public ListDeskStatePayload {
        lines = List.copyOf(lines);
        Objects.requireNonNull(status, "status");
    }

    private static ListDeskStatePayload read(RegistryFriendlyByteBuf buffer) {
        int containerId = buffer.readVarInt();
        int size = buffer.readVarInt();
        int first = buffer.readVarInt();
        int count = buffer.readVarInt();
        if (size < 0 || size > ListDeskLimits.MAX_ENTRIES)
            throw new DecoderException("list desk size " + size);
        if (first < 0 || first > size)
            throw new DecoderException("list desk chunk starts at " + first + " of " + size);
        if (count < 0 || count > ListDeskLimits.SYNC_CHUNK || first + count > size)
            throw new DecoderException("list desk chunk of " + count + " at " + first + " of " + size);
        List<DeskLine<ItemKey>> lines = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ItemKey key = ItemKey.STREAM_CODEC.decode(buffer);
            lines.add(new DeskLine<>(key, buffer.readVarInt()));
        }
        ListDeskStatus.Kind kind = kind(buffer.readUtf(MAX_KIND_NAME));
        ListDeskStatus status = new ListDeskStatus(kind, buffer.readVarInt(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readVarInt());
        return new ListDeskStatePayload(containerId, size, first, lines, status);
    }

    private static ListDeskStatus.Kind kind(String name) {
        for (ListDeskStatus.Kind kind : ListDeskStatus.Kind.values()) {
            if (kind.name().equals(name))
                return kind;
        }
        return ListDeskStatus.Kind.NONE;
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeVarInt(size);
        buffer.writeVarInt(first);
        buffer.writeVarInt(lines.size());
        for (DeskLine<ItemKey> line : lines) {
            ItemKey.STREAM_CODEC.encode(buffer, line.key());
            buffer.writeVarInt(line.amount());
        }
        buffer.writeUtf(status.kind().name(), MAX_KIND_NAME);
        buffer.writeVarInt(status.count());
        buffer.writeVarInt(status.skippedDone());
        buffer.writeVarInt(status.cutOff());
        buffer.writeVarInt(status.tooLarge());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
