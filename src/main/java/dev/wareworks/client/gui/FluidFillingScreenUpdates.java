package dev.wareworks.client.gui;

import dev.wareworks.content.station.FluidFillingMenu;
import dev.wareworks.network.FluidFillingRowsPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Where the filling station's rows payload lands on the client (ADR-095). The state belongs to the menu the player
 * has open right now, matched by its container id; a payload that arrives after the screen was closed or replaced is
 * dropped without a trace.
 * <p>
 * Client only: named from {@code network.WareworksNetwork} inside a handler body that never runs on a dedicated
 * server.
 */
public final class FluidFillingScreenUpdates {
    private FluidFillingScreenUpdates() {
    }

    /** The fluids of the warehouse and the status line of the open screen's station. */
    public static void onState(FluidFillingRowsPayload payload) {
        Player player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu instanceof FluidFillingMenu menu
                && menu.containerId == payload.containerId())
            menu.applyState(payload.state());
    }
}
