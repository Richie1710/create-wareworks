package dev.wareworks.client.gui;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.content.listdesk.ListDeskBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/**
 * The client's lookup of a List Desk block entity, for the menu's client factory (issue #59).
 * <p>
 * The menu lives in {@code content.listdesk} and is loaded on a dedicated server, so it must not name
 * {@code Minecraft} or {@code ClientLevel}. The lookup therefore lives here and is referenced by its fully qualified
 * name from the menu's client side only, which never runs on a server — the pattern of {@link ClientOptimizers}.
 * <p>
 * Client only.
 */
public final class ClientListDesks {
    private ClientListDesks() {
    }

    /**
     * The desk at {@code pos} in the client level, or {@code null} while no level is loaded or the block entity there
     * is missing or of another type.
     */
    @Nullable
    public static ListDeskBlockEntity at(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(pos) instanceof ListDeskBlockEntity desk)
            return desk;
        return null;
    }
}
