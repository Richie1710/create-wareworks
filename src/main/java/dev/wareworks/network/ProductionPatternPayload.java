package dev.wareworks.network;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionEntry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * Client → server: "put this item into that pattern entry" ({@code docs/warehouse-system.md} §3.5, ADR-024).
 * <p>
 * <b>Nothing in it is trusted, and nothing in it moves an item.</b> A pattern entry is a ghost item: the server writes
 * the {@link ItemKey} and the count into the station's pattern slot and never takes anything out of an inventory, so a
 * crafted payload cannot duplicate or swallow items — the worst it can do is write a pattern the sending player could
 * have written by clicking. The server still resolves the payload against the menu that player really has open
 * ({@code ProductionMenu#submitPattern}), checks their reach and clamps the indices and the count.
 *
 * @param containerId the menu the player has open
 * @param pattern     the pattern slot
 * @param entry       the entry: a grid cell, {@value ProductionPatterns#RESULT_ENTRY} for the result, or
 *                    {@code ProductionMenu#CLEAR_WHOLE_PATTERN} to empty the slot
 * @param key         the item to set, or empty to clear the entry
 * @param count       items per run (the server clamps it); for a fluid cell the millibuckets per run
 * @param fluid       issue #55: for a <b>fluid cell</b> ({@code entry} is {@value ProductionPatterns#FLUID_ENTRY_BASE} or
 *                    the next one) the fluid's registry id to set, or empty to clear the cell; {@code key} is then
 *                    ignored. Empty for every other entry. The server resolves the id against its own registry and
 *                    ignores one it has no fluid for, and clamps the amount to {@code 1..1000}. Issue #82: for the
 *                    <b>fluid result</b> ({@code entry} is {@value ProductionPatterns#FLUID_RESULT_ENTRY}) the fluid one
 *                    run makes, {@code count} its millibuckets, or empty to clear the fluid result
 */
public record ProductionPatternPayload(int containerId, int pattern, int entry, Optional<ItemKey> key, int count,
                                       Optional<String> fluid) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ProductionPatternPayload> TYPE =
            new CustomPacketPayload.Type<>(Wareworks.asResource("production_pattern"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ProductionPatternPayload> STREAM_CODEC =
            CustomPacketPayload.codec(ProductionPatternPayload::write, ProductionPatternPayload::new);

    public ProductionPatternPayload {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fluid, "fluid");
    }

    /** An item entry edit: the shape every payload had before issue #55. */
    public ProductionPatternPayload(int containerId, int pattern, int entry, Optional<ItemKey> key, int count) {
        this(containerId, pattern, entry, key, count, Optional.empty());
    }

    /**
     * Sets fluid cell {@code cell} (0 or 1) to {@code fluid} with {@code millibuckets} per run (issue #55). It names the
     * fluid and moves none.
     */
    public static ProductionPatternPayload setFluid(int containerId, int pattern, int cell, String fluid,
            int millibuckets) {
        return new ProductionPatternPayload(containerId, pattern, ProductionPatterns.FLUID_ENTRY_BASE + cell,
                Optional.empty(), millibuckets, Optional.of(Objects.requireNonNull(fluid, "fluid")));
    }

    /** Clears fluid cell {@code cell} (0 or 1) (issue #55). */
    public static ProductionPatternPayload clearFluid(int containerId, int pattern, int cell) {
        return new ProductionPatternPayload(containerId, pattern, ProductionPatterns.FLUID_ENTRY_BASE + cell,
                Optional.empty(), 1, Optional.empty());
    }

    /**
     * Sets the fluid result of a slot to {@code fluid} with {@code millibuckets} per run (issue #82); the item result is
     * cleared with it. It names the fluid and moves none.
     */
    public static ProductionPatternPayload setFluidResult(int containerId, int pattern, String fluid,
            int millibuckets) {
        return new ProductionPatternPayload(containerId, pattern, ProductionPatterns.FLUID_RESULT_ENTRY,
                Optional.empty(), millibuckets, Optional.of(Objects.requireNonNull(fluid, "fluid")));
    }

    /** Clears the fluid result of a slot (issue #82). */
    public static ProductionPatternPayload clearFluidResult(int containerId, int pattern) {
        return new ProductionPatternPayload(containerId, pattern, ProductionPatterns.FLUID_RESULT_ENTRY,
                Optional.empty(), 1, Optional.empty());
    }

    /** Whether this payload addresses the fluid result (issue #82). */
    public boolean isFluidResult() {
        return entry == ProductionPatterns.FLUID_RESULT_ENTRY;
    }

    /**
     * What a click on the result cell sends (issue #82, ADR-096), decided here so the screen and the tests share one rule.
     * A left click with a filled container whose fluid a Fluid Intake takes back ({@link FluidResults}) sets a fluid
     * result of 1000 mB, unless the slot already makes exactly that fluid: then the container itself becomes the item
     * result, the meaning such a click had before. Any other held item sets the item result, keeping the slot's item
     * amount. A right click, or a click with an empty hand, clears the result of either kind. Empty when the click
     * changes nothing.
     *
     * @param carried         what the cursor holds
     * @param clear           whether it is a right click
     * @param fluidResult     the slot's fluid result, as the screen shows it
     * @param itemResultCount the amount of the slot's item result, or empty when it has none
     */
    public static Optional<ProductionPatternPayload> resultCellClick(int containerId, int pattern, ItemStack carried,
            boolean clear, Optional<FluidCell> fluidResult, Optional<Integer> itemResultCount) {
        Objects.requireNonNull(carried, "carried");
        if (clear || carried.isEmpty()) {
            if (fluidResult.isPresent())
                return Optional.of(clearFluidResult(containerId, pattern));
            if (itemResultCount.isPresent())
                return Optional.of(clear(containerId, pattern, ProductionPatterns.RESULT_ENTRY));
            return Optional.empty();
        }
        Optional<String> fluid = PatternFluids.contained(carried).map(PatternFluids.Contained::fluid)
                .filter(FluidResults::canReturnThroughIntake);
        if (fluid.isPresent() && fluidResult.filter(made -> made.fluid().equals(fluid.get())).isEmpty())
            return Optional.of(setFluidResult(containerId, pattern, fluid.get(), FluidCell.BUCKET_MB));
        return Optional.of(set(containerId, pattern, ProductionPatterns.RESULT_ENTRY, ItemKey.of(carried),
                itemResultCount.orElse(ProductionEntry.MIN_COUNT)));
    }

    /** Whether this payload addresses a fluid cell rather than an item entry. */
    public boolean isFluidCell() {
        return entry >= ProductionPatterns.FLUID_ENTRY_BASE
                && entry < ProductionPatterns.FLUID_ENTRY_BASE + ProductionPatterns.FLUID_CELLS;
    }

    /** Sets an entry to {@code key}. */
    public static ProductionPatternPayload set(int containerId, int pattern, int entry, ItemKey key, int count) {
        return new ProductionPatternPayload(containerId, pattern, entry,
                Optional.of(Objects.requireNonNull(key, "key")), count);
    }

    /** Clears one entry. */
    public static ProductionPatternPayload clear(int containerId, int pattern, int entry) {
        return new ProductionPatternPayload(containerId, pattern, entry, Optional.empty(), 1);
    }

    /**
     * Clears a whole pattern slot, grid and result together ({@code ProductionMenu#CLEAR_WHOLE_PATTERN}). It is one
     * payload rather than ten, so emptying a slot is one edit against the menu's per-tick budget instead of a burst
     * that the budget would cut off half way through.
     */
    public static ProductionPatternPayload clearPattern(int containerId, int pattern) {
        return new ProductionPatternPayload(containerId, pattern, ProductionMenu.CLEAR_WHOLE_PATTERN,
                Optional.empty(), 1);
    }

    private ProductionPatternPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(),
                buffer.readBoolean() ? Optional.of(ItemKey.STREAM_CODEC.decode(buffer)) : Optional.empty(),
                buffer.readVarInt(),
                buffer.readBoolean() ? Optional.of(buffer.readUtf(FluidCell.MAX_ID_LENGTH)) : Optional.empty());
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeVarInt(pattern);
        buffer.writeVarInt(entry);
        buffer.writeBoolean(key.isPresent());
        key.ifPresent(value -> ItemKey.STREAM_CODEC.encode(buffer, value));
        buffer.writeVarInt(count);
        // Appended after the count (issue #55): an item edit pays one zero byte for it.
        buffer.writeBoolean(fluid.isPresent());
        fluid.ifPresent(value -> buffer.writeUtf(value, FluidCell.MAX_ID_LENGTH));
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
