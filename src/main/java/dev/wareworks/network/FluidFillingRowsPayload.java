package dev.wareworks.network;

import java.util.Objects;

import dev.wareworks.Wareworks;
import dev.wareworks.content.station.FluidFillingScreenState;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: the fluids of the warehouse and the status line of a fluid filling station (ADR-095), for the one
 * player whose screen of it is open.
 * <p>
 * Sent only when something changed, at most every {@code FluidFillingMenu#REFRESH_INTERVAL_TICKS} ticks, so a station
 * nobody looks at costs no packet at all. Reading is bounded by {@link FluidFillingScreenState}.
 *
 * @param containerId the menu the payload belongs to; the screen ignores a payload for another menu
 * @param state       the rows and the status as the screen renders them
 */
public record FluidFillingRowsPayload(int containerId, FluidFillingScreenState state) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FluidFillingRowsPayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("fluid_filling_rows"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FluidFillingRowsPayload> STREAM_CODEC =
            CustomPacketPayload.codec(FluidFillingRowsPayload::write, FluidFillingRowsPayload::new);

    public FluidFillingRowsPayload {
        Objects.requireNonNull(state, "state");
    }

    private FluidFillingRowsPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readVarInt(), FluidFillingScreenState.read(buffer));
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        state.write(buffer);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
