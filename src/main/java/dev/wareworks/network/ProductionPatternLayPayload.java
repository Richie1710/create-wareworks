package dev.wareworks.network;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.Wareworks;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.RecipeTagCells;
import dev.wareworks.core.crafting.CraftGrid;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionEntry;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Client → server: "lay this recipe into that pattern of the production station I have open", what a recipe viewer's
 * transfer button sends there (ADR-076). The sibling of {@link TerminalCraftLayPayload}, with the same bounds on the
 * same reasoning: each of the nine cells carries candidates, and the server picks one item per cell.
 * <p>
 * <b>Two kinds of recipe.</b> With {@code crafting} the cells are the recipe's own grid: the counts and the result are
 * ignored, and the server looks the picked grid up in its own crafting recipes, which also say the result. Without it
 * the recipe belongs to a machine the server knows nothing about, so {@code counts} and {@code result} are the client's
 * word. That trusts nothing a player's clicks could not set anyway: a pattern is ghost items, written item by item from
 * whatever the client names ({@link ProductionPatternPayload}), and it moves nothing.
 *
 * @param containerId the menu the player has open
 * @param pattern     the pattern slot to overwrite
 * @param crafting    whether the cells are a crafting grid the server checks
 * @param cells       per cell, row-major, the items it accepts in the recipe's order; an empty list is an empty cell
 * @param counts      per cell the items of one run, parallel to {@code cells}
 * @param result      what one run makes; empty only with {@code crafting}
 * @param tags        per cell, parallel to {@code cells}, the item tag the client proposes for the recipe's ingredient
 *                    there (ADR-082, {@code RecipeTagCells#tagFor}): the server writes such a cell as an "is tagged"
 *                    Attribute Filter when its own copy of {@code recipe} names that tag as an ingredient and the tag
 *                    holds the item it picked and not the result ({@code RecipeTagCells#filterFor}). An id that is no
 *                    valid resource location reads as no tag
 * @param recipe      the id of the recipe the viewer laid, the server's only source of which ingredients are tags; empty
 *                    lays every cell exact
 * @param fluids      the fluid cells the recipe needs (issue #55, ADR-089), at most {@value FluidCell#MAX_PER_PATTERN}
 *                    with distinct fluids; the server keeps only fluids it has and replaces the slot's fluid cells with
 *                    them. Empty for a crafting recipe and for a recipe without a fluid
 * @param fluidResult the fluid one run makes (issue #82, ADR-096), instead of {@code result}: never both. Empty for a
 *                    crafting recipe and for every recipe that makes an item. It is the last section on the wire, so a
 *                    payload written without it reads as empty
 */
public record ProductionPatternLayPayload(int containerId, int pattern, boolean crafting, List<List<ItemKey>> cells,
                                          List<Integer> counts, Optional<ProductionEntry<ItemKey>> result,
                                          List<Optional<ResourceLocation>> tags, Optional<ResourceLocation> recipe,
                                          List<FluidCell> fluids, Optional<FluidCell> fluidResult)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ProductionPatternLayPayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("production_pattern_lay"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ProductionPatternLayPayload> STREAM_CODEC =
            CustomPacketPayload.codec(ProductionPatternLayPayload::write, ProductionPatternLayPayload::decode);

    public ProductionPatternLayPayload {
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(counts, "counts");
        Objects.requireNonNull(result, "result");
        List<List<ItemKey>> copied = new ArrayList<>(cells.size());
        for (List<ItemKey> cell : cells)
            copied.add(List.copyOf(Objects.requireNonNull(cell, "cell")));
        cells = List.copyOf(copied);
        counts = List.copyOf(counts);
        tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
        Objects.requireNonNull(recipe, "recipe");
        fluids = List.copyOf(Objects.requireNonNull(fluids, "fluids"));
        Objects.requireNonNull(fluidResult, "fluidResult");
    }

    /** A lay of a recipe that makes an item: every lay before issue #82. */
    public ProductionPatternLayPayload(int containerId, int pattern, boolean crafting, List<List<ItemKey>> cells,
            List<Integer> counts, Optional<ProductionEntry<ItemKey>> result, List<Optional<ResourceLocation>> tags,
            Optional<ResourceLocation> recipe, List<FluidCell> fluids) {
        this(containerId, pattern, crafting, cells, counts, result, tags, recipe, fluids, Optional.empty());
    }

    /** A lay without fluid cells: every recipe before issue #55. */
    public ProductionPatternLayPayload(int containerId, int pattern, boolean crafting, List<List<ItemKey>> cells,
            List<Integer> counts, Optional<ProductionEntry<ItemKey>> result, List<Optional<ResourceLocation>> tags,
            Optional<ResourceLocation> recipe) {
        this(containerId, pattern, crafting, cells, counts, result, tags, recipe, List.of());
    }

    /** A lay without tags: every cell exact, as before ADR-082. */
    public ProductionPatternLayPayload(int containerId, int pattern, boolean crafting, List<List<ItemKey>> cells,
            List<Integer> counts, Optional<ProductionEntry<ItemKey>> result) {
        this(containerId, pattern, crafting, cells, counts, result,
                Collections.nCopies(cells.size(), Optional.empty()), Optional.empty());
    }

    /**
     * Whether the payload has the one shape the server accepts ({@link TerminalCraftLayPayload#wellFormed(List)}, one
     * count per cell, and exactly one result, an item or a fluid, unless the server finds it itself).
     */
    public boolean wellFormed() {
        return TerminalCraftLayPayload.wellFormed(cells) && counts.size() == cells.size()
                && tags.size() == cells.size() && (crafting || result.isPresent() || fluidResult.isPresent())
                && !(result.isPresent() && fluidResult.isPresent())
                && fluidResult.map(fluid -> fluid.fluid().length() <= FluidCell.MAX_ID_LENGTH).orElse(true)
                && tags.stream().allMatch(tag -> tag.isEmpty()
                        || tag.get().toString().length() <= RecipeTagCells.MAX_TAG_LENGTH)
                && recipe.map(id -> id.toString().length() <= RecipeTagCells.MAX_TAG_LENGTH).orElse(true)
                && fluids.size() <= FluidCell.MAX_PER_PATTERN
                && fluids.stream().allMatch(fluid -> fluid.fluid().length() <= FluidCell.MAX_ID_LENGTH);
    }

    /**
     * The lay a client sends: the cells as they are when they fit {@value TerminalCraftLayPayload#MAX_BYTES} bytes,
     * otherwise cut the way {@link TerminalCraftLayPayload#fitted} cuts them. Empty when even one candidate per cell
     * does not fit, or for any other shape.
     */
    public static Optional<ProductionPatternLayPayload> fitted(int containerId, int pattern, boolean crafting,
            List<? extends List<ItemKey>> cells, List<Integer> counts, Optional<ProductionEntry<ItemKey>> result,
            List<Optional<ResourceLocation>> tags, Optional<ResourceLocation> recipe, RegistryAccess registries,
            ConnectionType connectionType) {
        return fitted(containerId, pattern, crafting, cells, counts, result, tags, recipe, List.of(), registries,
                connectionType);
    }

    /** {@link #fitted} with the recipe's fluid cells (issue #55), for a recipe that makes an item. */
    public static Optional<ProductionPatternLayPayload> fitted(int containerId, int pattern, boolean crafting,
            List<? extends List<ItemKey>> cells, List<Integer> counts, Optional<ProductionEntry<ItemKey>> result,
            List<Optional<ResourceLocation>> tags, Optional<ResourceLocation> recipe, List<FluidCell> fluids,
            RegistryAccess registries, ConnectionType connectionType) {
        return fitted(containerId, pattern, crafting, cells, counts, result, tags, recipe, fluids, Optional.empty(),
                registries, connectionType);
    }

    /** {@link #fitted} with the recipe's fluid cells (issue #55) and its fluid result (issue #82). */
    public static Optional<ProductionPatternLayPayload> fitted(int containerId, int pattern, boolean crafting,
            List<? extends List<ItemKey>> cells, List<Integer> counts, Optional<ProductionEntry<ItemKey>> result,
            List<Optional<ResourceLocation>> tags, Optional<ResourceLocation> recipe, List<FluidCell> fluids,
            Optional<FluidCell> fluidResult, RegistryAccess registries, ConnectionType connectionType) {
        Objects.requireNonNull(registries, "registries");
        Objects.requireNonNull(connectionType, "connectionType");
        if (!TerminalCraftLayPayload.wellFormed(cells))
            return Optional.empty();
        int limit = 0;
        for (List<ItemKey> cell : cells)
            limit = Math.max(limit, cell.size());
        while (true) {
            List<List<ItemKey>> cut = new ArrayList<>(cells.size());
            for (List<ItemKey> cell : cells)
                cut.add(cell.subList(0, Math.min(cell.size(), limit)));
            ProductionPatternLayPayload payload =
                    new ProductionPatternLayPayload(containerId, pattern, crafting, cut, counts, result, tags, recipe,
                            fluids, fluidResult);
            if (!payload.wellFormed())
                return Optional.empty();
            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries, connectionType);
            try {
                payload.writeBody(buffer);
                if (buffer.readableBytes() <= TerminalCraftLayPayload.MAX_BYTES)
                    return Optional.of(payload);
            } finally {
                buffer.release();
            }
            if (limit <= 1)
                return Optional.empty();
            limit = (limit + 1) / 2;
        }
    }

    /**
     * Reads what {@link #write} wrote and refuses every other shape before reading further, as
     * {@link TerminalCraftLayPayload} does; a count is clamped by the pattern's own rule on the way in.
     *
     * @throws DecoderException for any other shape
     */
    private static ProductionPatternLayPayload decode(RegistryFriendlyByteBuf buffer) {
        if (buffer.readableBytes() > TerminalCraftLayPayload.MAX_BYTES)
            throw new DecoderException("A recipe is laid in at most " + TerminalCraftLayPayload.MAX_BYTES
                    + " bytes, not " + buffer.readableBytes());
        int containerId = buffer.readVarInt();
        int pattern = buffer.readVarInt();
        boolean crafting = buffer.readBoolean();
        int size = buffer.readVarInt();
        if (size != CraftGrid.SIZE)
            throw new DecoderException("A recipe is laid into " + CraftGrid.SIZE
                    + " cells, not " + size);
        List<List<ItemKey>> cells = new ArrayList<>(size);
        List<Integer> counts = new ArrayList<>(size);
        List<Optional<ResourceLocation>> tags = new ArrayList<>(size);
        for (int cell = 0; cell < size; cell++) {
            int candidates = buffer.readVarInt();
            if (candidates < 0 || candidates > TerminalCraftLayPayload.MAX_CANDIDATES)
                throw new DecoderException("Cell " + cell + " claims " + candidates + " candidates, at most "
                        + TerminalCraftLayPayload.MAX_CANDIDATES + " are allowed");
            List<ItemKey> keys = new ArrayList<>(candidates);
            for (int i = 0; i < candidates; i++)
                keys.add(ItemKey.STREAM_CODEC.decode(buffer));
            cells.add(keys);
            counts.add(ProductionEntry.clampCellCount(buffer.readVarInt()));
            // An id that does not parse is no tag, never a decoder error: the cell is then laid exact.
            tags.add(buffer.readBoolean()
                    ? Optional.ofNullable(ResourceLocation.tryParse(buffer.readUtf(RecipeTagCells.MAX_TAG_LENGTH)))
                    : Optional.empty());
        }
        Optional<ProductionEntry<ItemKey>> result = Optional.empty();
        if (buffer.readBoolean()) {
            ItemKey key = ItemKey.STREAM_CODEC.decode(buffer);
            result = Optional.of(new ProductionEntry<>(key, ProductionEntry.clampCellCount(buffer.readVarInt())));
        }
        // Like a tag: an id that does not parse is no recipe, and every cell is laid exact.
        Optional<ResourceLocation> recipe = buffer.readBoolean()
                ? Optional.ofNullable(ResourceLocation.tryParse(buffer.readUtf(RecipeTagCells.MAX_TAG_LENGTH)))
                : Optional.empty();
        // Fluid cells are the last section (issue #55); an id or an amount that is out of range is clamped or dropped.
        int fluidCount = Math.min(Math.max(0, buffer.readVarInt()), FluidCell.MAX_PER_PATTERN);
        List<FluidCell> fluids = new ArrayList<>(fluidCount);
        for (int i = 0; i < fluidCount; i++) {
            String fluid = buffer.readUtf(FluidCell.MAX_ID_LENGTH);
            int amount = buffer.readVarInt();
            if (!fluid.isBlank() && fluids.stream().noneMatch(other -> other.fluid().equals(fluid)))
                fluids.add(FluidCell.sanitized(fluid, amount));
        }
        // The fluid result is appended after the fluid cells (issue #82); a payload written before it ends here.
        Optional<FluidCell> fluidResult = Optional.empty();
        if (buffer.isReadable() && buffer.readBoolean()) {
            String fluid = buffer.readUtf(FluidCell.MAX_ID_LENGTH);
            int amount = buffer.readVarInt();
            if (!fluid.isBlank())
                fluidResult = Optional.of(FluidCell.sanitized(fluid, amount));
        }
        return new ProductionPatternLayPayload(containerId, pattern, crafting, cells, counts, result, tags, recipe,
                fluids, fluidResult);
    }

    /** @throws EncoderException when the payload is not well-formed; {@link #fitted} never builds such a payload */
    private void write(RegistryFriendlyByteBuf buffer) {
        if (!wellFormed())
            throw new EncoderException("A recipe is laid as nine cells of bounded candidates with one count each");
        writeBody(buffer);
    }

    private void writeBody(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeVarInt(pattern);
        buffer.writeBoolean(crafting);
        buffer.writeVarInt(cells.size());
        for (int cell = 0; cell < cells.size(); cell++) {
            buffer.writeVarInt(cells.get(cell).size());
            for (ItemKey key : cells.get(cell))
                ItemKey.STREAM_CODEC.encode(buffer, key);
            buffer.writeVarInt(counts.get(cell));
            Optional<ResourceLocation> tag = tags.get(cell);
            buffer.writeBoolean(tag.isPresent());
            tag.ifPresent(id -> buffer.writeUtf(id.toString(), RecipeTagCells.MAX_TAG_LENGTH));
        }
        buffer.writeBoolean(result.isPresent());
        result.ifPresent(entry -> {
            ItemKey.STREAM_CODEC.encode(buffer, entry.key());
            buffer.writeVarInt(entry.count());
        });
        buffer.writeBoolean(recipe.isPresent());
        recipe.ifPresent(id -> buffer.writeUtf(id.toString(), RecipeTagCells.MAX_TAG_LENGTH));
        buffer.writeVarInt(fluids.size());
        for (FluidCell fluid : fluids) {
            buffer.writeUtf(fluid.fluid(), FluidCell.MAX_ID_LENGTH);
            buffer.writeVarInt(fluid.millibuckets());
        }
        buffer.writeBoolean(fluidResult.isPresent());
        fluidResult.ifPresent(fluid -> {
            buffer.writeUtf(fluid.fluid(), FluidCell.MAX_ID_LENGTH);
            buffer.writeVarInt(fluid.millibuckets());
        });
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
