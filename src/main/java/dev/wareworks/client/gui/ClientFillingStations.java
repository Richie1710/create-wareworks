package dev.wareworks.client.gui;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/**
 * The client's lookup of a fluid filling station, for the menu's client factory (ADR-095), the pattern of
 * {@link ClientOptimizers}: the menu lives in common code and names this class only by its full name from inside
 * {@code FluidFillingMenu#createOnClient}, which never runs on a dedicated server.
 * <p>
 * Client only.
 */
public final class ClientFillingStations {
    private ClientFillingStations() {
    }

    /** The station at {@code pos} in the client level, or {@code null} while there is none. */
    @Nullable
    public static FluidFillingStationBlockEntity at(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(pos) instanceof FluidFillingStationBlockEntity station)
            return station;
        return null;
    }
}
