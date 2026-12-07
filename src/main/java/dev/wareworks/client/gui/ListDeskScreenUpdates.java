package dev.wareworks.client.gui;

import dev.wareworks.content.listdesk.ListDeskMenu;
import dev.wareworks.network.ListDeskStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Where the List Desk payload lands on the client (issue #59).
 * <p>
 * The chunk is applied to the menu the player has open <b>right now</b>, matched by its container id, whether or not
 * its screen is in front (a recipe viewer's screen may cover it). A chunk for a menu that is gone is dropped, and so is
 * one that does not fit the shown list ({@link ListDeskMenu#applyState}); nothing escapes the network handler.
 * <p>
 * Client only: named from {@code network.WareworksNetwork} inside a handler body that never runs on a dedicated
 * server.
 */
public final class ListDeskScreenUpdates {
    private ListDeskScreenUpdates() {
    }

    /** One chunk of the list and the status of this player's last action. */
    public static void onState(ListDeskStatePayload payload) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu instanceof ListDeskMenu menu
                && menu.containerId == payload.containerId())
            menu.applyState(payload);
    }
}
