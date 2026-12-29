package dev.wareworks.network;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidKey;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Client → server: a click on a fluid cell of a fluid filling station's screen (ADR-095), selecting that fluid; an
 * empty fluid clears the selection.
 * <p>
 * The fluid is read with {@code FluidStack.OPTIONAL_STREAM_CODEC}, so a crafted empty stack clears the selection
 * instead of throwing and disconnecting the sender. The server resolves the payload against the menu the player really
 * has open ({@code FluidFillingMenu#submitSelect}) and the station refuses a fluid a crane cannot carry.
 *
 * @param containerId the menu the click was made in
 * @param fluid       the fluid to select, empty to clear the selection
 */
public record FluidFillingSelectPayload(int containerId, Optional<FluidKey> fluid) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FluidFillingSelectPayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("fluid_filling_select"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FluidFillingSelectPayload> STREAM_CODEC =
            CustomPacketPayload.codec(FluidFillingSelectPayload::write, FluidFillingSelectPayload::new);

    public FluidFillingSelectPayload {
        Objects.requireNonNull(fluid, "fluid");
    }

    private FluidFillingSelectPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readVarInt(), FluidKey.fromStack(FluidStack.OPTIONAL_STREAM_CODEC.decode(buffer)));
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        FluidStack.OPTIONAL_STREAM_CODEC.encode(buffer, fluid.map(key -> key.toStack(1)).orElse(FluidStack.EMPTY));
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
