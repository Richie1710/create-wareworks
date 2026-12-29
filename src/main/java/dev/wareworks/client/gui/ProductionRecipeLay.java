package dev.wareworks.client.gui;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.network.ProductionPatternLayPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The client half of laying a recipe viewer's recipe into a production station's pattern (ADR-076), free of every
 * viewer's own types, as {@link TerminalRecipeLay} is for the terminal. The lay goes into the pattern slot the screen
 * has selected, and what it overwrites there is the player's choice of tab. Nothing is decided here: the server picks
 * the items, checks a crafting recipe, writes the slot and pushes it back.
 * <p>
 * Client only: it is named from the recipe viewer integrations, which only a client loads.
 */
public final class ProductionRecipeLay {
    private ProductionRecipeLay() {
    }

    /** Whether the player still has {@code menu} open with its screen behind the viewer. Cheap: asked every tick. */
    public static boolean canLay(ProductionMenu menu) {
        Objects.requireNonNull(menu, "menu");
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.containerMenu == menu
                && WarehouseProductionScreen.forMenu(menu.containerId).isPresent();
    }

    /**
     * Asks the server to lay a recipe into the selected pattern.
     *
     * @param crafting whether {@code cells} are a crafting grid, which the server looks up and which names its result
     * @param cells    the nine cells row-major, each with its candidates
     * @param counts   per cell the items of one run
     * @param result   what one run makes; empty only with {@code crafting}
     * @param tags     per cell the item tag the client proposes for its ingredient (ADR-082); the server decides
     *                 whether the cell becomes a filter
     * @param recipe   the laid recipe's id, which the server reads its tags from; empty lays every cell exact
     * @return whether the lay was sent
     */
    public static boolean lay(ProductionMenu menu, boolean crafting, List<List<ItemKey>> cells, List<Integer> counts,
            Optional<ProductionEntry<ItemKey>> result, List<Optional<ResourceLocation>> tags,
            Optional<ResourceLocation> recipe) {
        return lay(menu, crafting, cells, counts, result, tags, recipe, List.of());
    }

    /** {@link #lay} for a recipe with fluid inputs, which become the pattern's fluid cells (issue #55, ADR-089). */
    public static boolean lay(ProductionMenu menu, boolean crafting, List<List<ItemKey>> cells, List<Integer> counts,
            Optional<ProductionEntry<ItemKey>> result, List<Optional<ResourceLocation>> tags,
            Optional<ResourceLocation> recipe, List<FluidCell> fluids) {
        return lay(menu, crafting, cells, counts, result, tags, recipe, fluids, Optional.empty());
    }

    /**
     * {@link #lay} for a recipe that makes a fluid (issue #82, ADR-096): {@code fluidResult} is what one run makes, and
     * {@code result} is then empty; the server checks that the fluid has a bucket.
     */
    public static boolean lay(ProductionMenu menu, boolean crafting, List<List<ItemKey>> cells, List<Integer> counts,
            Optional<ProductionEntry<ItemKey>> result, List<Optional<ResourceLocation>> tags,
            Optional<ResourceLocation> recipe, List<FluidCell> fluids, Optional<FluidCell> fluidResult) {
        Objects.requireNonNull(menu, "menu");
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        Optional<WarehouseProductionScreen> screen = WarehouseProductionScreen.forMenu(menu.containerId);
        if (!canLay(menu) || screen.isEmpty() || connection == null)
            return false;
        Optional<ProductionPatternLayPayload> payload = ProductionPatternLayPayload.fitted(menu.containerId,
                screen.get().selectedPattern(), crafting, cells, counts, result, tags, recipe, fluids, fluidResult,
                connection.registryAccess(),
                connection.getConnectionType());
        payload.ifPresent(PacketDistributor::sendToServer);
        return payload.isPresent();
    }
}
