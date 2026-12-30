package dev.wareworks.content.station;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.gui.menu.MenuBase;

import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseRegistry;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.FixedSlotsItemHandler;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crafting.CraftGrid;
import dev.wareworks.core.crafting.IngredientPicker;
import dev.wareworks.core.production.CrafterGrid;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.network.ProductionPatternLayPayload;
import dev.wareworks.network.ProductionScreenPayload;
import dev.wareworks.network.ProductionSelectorPayload;
import dev.wareworks.registry.WareworksMenuTypes;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The menu behind a warehouse production station's screen ({@code docs/warehouse-system.md} §3.5, ADR-024).
 * <p>
 * It owns the same two things the terminal's menu owns, for the same reasons:
 * <ul>
 * <li><b>Real slots</b> for the station's buffer, so a player can take delivered ingredients back out by hand
 * (insertion is refused, exactly as it is for automation), plus the player inventory;</li>
 * <li>the <b>throttled push</b> of the patterns and the station's production orders to the one player who has this
 * menu open ({@link ProductionScreenPayload}). Pattern entries are items with data components and must never travel in
 * a block entity update tag, which is part of every chunk packet.</li>
 * </ul>
 * <b>The pattern cells are not slots.</b> They are ghost items: a click sends {@code ProductionPatternPayload} and the
 * server writes the entry, so editing a pattern can never consume, duplicate or swallow an item. The client is only
 * allowed to <i>ask</i>; {@link #submitPattern}, {@link #submitCancel} and {@link #submitResume} resolve the request
 * against the menu the sending player really has open and the station validates the rest. {@code submitResume} is the
 * safety stop's way back from inside the screen (M20): it carries no item at all, because the station's own patterns
 * decide what may be resumed.
 * <p>
 * Fields set while the super constructor runs must not have initializers, for the reason spelled out in
 * {@code WarehouseTerminalMenu}: a subclass initializer runs after {@code super(...)} and would overwrite them.
 */
public class ProductionMenu extends MenuBase<WarehouseProductionBlockEntity> {
    /** How often the server pushes patterns and orders to an open screen (game ticks). */
    public static final int REFRESH_INTERVAL_TICKS = 10;
    /** Pattern edits and cancellations of one menu answered in the same tick; a player clicks at most once per tick. */
    public static final int MAX_EDITS_PER_TICK = 8;
    /** {@code entry} of a {@code ProductionPatternPayload} that clears a whole pattern slot instead of one cell. */
    public static final int CLEAR_WHOLE_PATTERN = -1;

    private static final long NEVER = Long.MIN_VALUE;

    /** Set during the super constructor (see the class comment): no initializers here. */
    private int bufferSlots;
    private int patternSlots;
    private ProductionMenuLayout layout;
    private IItemHandler bufferHandler;

    /** Server side only; likewise without initializers. */
    private long lastPushGameTime;
    private boolean pushPending;
    private long editBudgetGameTime;
    private int editsThisTick;
    private long layBudgetGameTime;
    @Nullable
    private ProductionScreenState lastState;

    /** Client: Registrate's menu factory, with the extra data the server wrote when the screen was opened. */
    public ProductionMenu(MenuType<?> type, int id, Inventory inv, RegistryFriendlyByteBuf extraData) {
        super(type, id, inv, extraData);
    }

    /** Server: built by the station's menu provider. */
    public ProductionMenu(MenuType<?> type, int id, Inventory inv, WarehouseProductionBlockEntity station) {
        super(type, id, inv, station);
    }

    /** Server: the menu of {@code station} for {@code inventory}'s player. */
    public static ProductionMenu create(int id, Inventory inventory, WarehouseProductionBlockEntity station) {
        return new ProductionMenu(WareworksMenuTypes.WAREHOUSE_PRODUCTION.get(), id, inventory, station);
    }

    /**
     * Client: the block entity behind the screen, at the position the server wrote into the extra data. Named by its
     * full name for the dist reason spelled out in {@code WarehouseTerminalMenu#createOnClient}.
     */
    @OnlyIn(Dist.CLIENT)
    @Override
    protected WarehouseProductionBlockEntity createOnClient(RegistryFriendlyByteBuf extraData) {
        BlockPos pos = extraData.readBlockPos();
        bufferSlots = Math.max(1, extraData.readVarInt());
        patternSlots = Math.max(1, extraData.readVarInt());
        return dev.wareworks.client.gui.ClientProductionStations.at(pos);
    }

    @Override
    protected void initAndReadInventory(WarehouseProductionBlockEntity station) {
        if (station != null) {
            if (bufferSlots <= 0)
                bufferSlots = station.bufferSlots(); // server side: the block entity is authoritative
            if (patternSlots <= 0)
                patternSlots = station.patterns().size();
        }
        bufferSlots = Math.max(1, bufferSlots);
        patternSlots = Math.max(1, Math.min(patternSlots, ProductionPatterns.MAX_SLOTS));
        // One size for both sides, whatever the local handler has (FixedSlotsItemHandler, as for the terminal).
        bufferHandler = new FixedSlotsItemHandler(
                station != null ? station.menuBuffer() : new ItemStackHandler(bufferSlots), bufferSlots);
        layout = new ProductionMenuLayout(bufferSlots, patternSlots);
        lastPushGameTime = NEVER;
        pushPending = true;
        editBudgetGameTime = NEVER;
        editsThisTick = 0;
        layBudgetGameTime = NEVER;
        lastState = null;
    }

    @Override
    protected void addSlots() {
        for (int slot = 0; slot < bufferSlots; slot++)
            addSlot(new BufferSlot(bufferHandler, slot, layout.bufferSlotX(slot), layout.bufferSlotY(slot)));
        addPlayerSlots(layout.playerSlotsX(), layout.playerSlotsY());
    }

    @Override
    protected void saveData(WarehouseProductionBlockEntity station) {
    }

    /** Where everything sits in the window; the same on both sides. */
    public ProductionMenuLayout layout() {
        return layout;
    }

    /** The station this menu belongs to; {@code null} on a client whose block entity is not loaded. */
    @Nullable
    public WarehouseProductionBlockEntity station() {
        return contentHolder;
    }

    public int bufferSlots() {
        return bufferSlots;
    }

    public int patternSlots() {
        return patternSlots;
    }

    /**
     * Delivered ingredients can be taken out by hand, nothing can be put in: a shift-click in the buffer moves items
     * into the player inventory, a shift-click in the player inventory does nothing.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem() || index >= bufferSlots)
            return ItemStack.EMPTY;
        ItemStack remainder = slot.getItem().copy();
        ItemStack moved = remainder.copy();
        if (!moveItemStackTo(remainder, bufferSlots, slots.size(), true))
            return ItemStack.EMPTY;
        slot.setByPlayer(remainder.isEmpty() ? ItemStack.EMPTY : remainder.copy());
        slot.setChanged();
        return moved;
    }

    // --- pattern editing -----------------------------------------------------------------------------------------

    /**
     * Server: the edit of a {@code ProductionPatternPayload}, resolved against the menu {@code player} really has open.
     * Returns empty (and does nothing) when the player has no production menu open, the id does not match, or this menu
     * has already answered {@value #MAX_EDITS_PER_TICK} edits in the current tick — so neither a crafted payload nor a
     * flood of them can reach a station.
     *
     * @param entry {@value #CLEAR_WHOLE_PATTERN} clears the whole pattern slot; otherwise the entry to write
     * @param key   the item to put into the entry, or empty to clear it
     * @return whether anything changed
     */
    public static Optional<Boolean> submitPattern(@Nullable Player player, int containerId, int pattern, int entry,
            Optional<ItemKey> key, int count) {
        return submitPattern(player, containerId, pattern, entry, key, count, Optional.empty());
    }

    /**
     * {@link #submitPattern(Player, int, int, int, Optional, int)} with the fluid of a fluid cell (issue #55, ADR-089):
     * an {@code entry} of {@code ProductionPatterns#FLUID_ENTRY_BASE} or the next one is a fluid cell, set to
     * {@code fluid} with {@code count} millibuckets per run, or cleared when {@code fluid} is empty; {@code key} is
     * ignored there. Any other entry ignores {@code fluid}.
     */
    public static Optional<Boolean> submitPattern(@Nullable Player player, int containerId, int pattern, int entry,
            Optional<ItemKey> key, int count, Optional<String> fluid) {
        ProductionMenu menu = resolve(player, containerId);
        if (menu == null)
            return Optional.empty();
        if (entry >= ProductionPatterns.FLUID_ENTRY_BASE
                && entry < ProductionPatterns.FLUID_ENTRY_BASE + ProductionPatterns.FLUID_CELLS)
            return Optional.of(menu.editFluid(player, pattern, entry - ProductionPatterns.FLUID_ENTRY_BASE,
                    fluid.orElse(null), count));
        if (entry == ProductionPatterns.FLUID_RESULT_ENTRY)
            return Optional.of(menu.editFluidResult(player, pattern, fluid, count));
        return Optional.of(menu.edit(player, pattern, entry, key.orElse(null), count));
    }

    /**
     * Server: the cancellation of a {@code ProductionCancelPayload}, resolved the same way. The order is only cancelled
     * when it really runs at <b>this</b> station, so a crafted payload cannot reach into another aisle.
     *
     * @return whether an order was cancelled
     */
    public static Optional<Boolean> submitCancel(@Nullable Player player, int containerId, UUID orderId) {
        ProductionMenu menu = resolve(player, containerId);
        if (menu == null || orderId == null)
            return Optional.empty();
        return Optional.of(menu.cancel(player, orderId));
    }

    /** The menu {@code player} really has open, if it is this kind and still has budget in this tick. */
    @Nullable
    private static ProductionMenu resolve(@Nullable Player player, int containerId) {
        if (player == null || player.level() == null || player.level().isClientSide)
            return null;
        if (!(player.containerMenu instanceof ProductionMenu menu) || menu.containerId != containerId)
            return null;
        return menu.takeEditBudget() ? menu : null;
    }

    /**
     * Server: writes one pattern entry, or clears the whole slot; every check happens in the station. A filter the
     * station refuses (ADR-082: too large, or it lets the slot's result through) is said over the hotbar, because the
     * cell simply staying as it was would explain nothing.
     */
    private boolean edit(Player player, int pattern, int entry, @Nullable ItemKey key, int count) {
        if (!mayEdit(player))
            return false;
        boolean changed;
        if (entry == CLEAR_WHOLE_PATTERN) {
            changed = contentHolder.clearPattern(pattern);
        } else {
            WarehouseProductionBlockEntity.EditOutcome outcome =
                    contentHolder.editPatternEntry(pattern, entry, key, count);
            String refusal = outcome.langKey();
            if (refusal != null)
                player.displayClientMessage(WareworksLang.translateDirect(refusal), true);
            changed = outcome == WarehouseProductionBlockEntity.EditOutcome.CHANGED;
        }
        if (changed)
            markDirty();
        return changed;
    }

    /** Server: writes one fluid cell (issue #55); a refusal is said over the hotbar like a refused filter. */
    private boolean editFluid(Player player, int pattern, int cell, @Nullable String fluid, int count) {
        if (!mayEdit(player))
            return false;
        WarehouseProductionBlockEntity.EditOutcome outcome = contentHolder.editFluidCell(pattern, cell, fluid, count);
        String refusal = outcome.langKey();
        if (refusal != null)
            player.displayClientMessage(WareworksLang.translateDirect(refusal), true);
        boolean changed = outcome == WarehouseProductionBlockEntity.EditOutcome.CHANGED;
        if (changed)
            markDirty();
        return changed;
    }

    /**
     * Server: writes or clears the fluid result of a pattern (issue #82); a refusal (no bucket, one of its own fluids) is
     * said over the hotbar like a refused fluid cell.
     */
    private boolean editFluidResult(Player player, int pattern, Optional<String> fluid, int count) {
        if (!mayEdit(player))
            return false;
        if (fluid.isPresent() && (fluid.get().isBlank() || fluid.get().length() > FluidCell.MAX_ID_LENGTH))
            return false;
        WarehouseProductionBlockEntity.EditOutcome outcome = contentHolder.editFluidResult(pattern,
                fluid.map(id -> FluidCell.sanitized(id, count)));
        String refusal = outcome.langKey();
        if (refusal != null)
            player.displayClientMessage(WareworksLang.translateDirect(refusal), true);
        boolean changed = outcome == WarehouseProductionBlockEntity.EditOutcome.CHANGED;
        if (changed)
            markDirty();
        return changed;
    }

    /**
     * Server: the lay of a {@code ProductionPatternLayPayload}, resolved like every edit, and at most one per tick: it
     * reads the buffer and asks the aisle about the candidates it compares, as a lay at a terminal does.
     *
     * @return what became of it; empty for everything dropped
     */
    public static Optional<LayResult> submitLay(@Nullable Player player, ProductionPatternLayPayload payload) {
        if (player == null || payload == null || !payload.wellFormed() || player instanceof FakePlayer)
            return Optional.empty();
        ProductionMenu menu = resolve(player, payload.containerId());
        if (menu == null || !menu.takeLayBudget())
            return Optional.empty();
        return Optional.of(menu.lay(player, payload));
    }

    /**
     * Server: overwrites a pattern slot with a recipe from a recipe viewer (ADR-076). {@link IngredientPicker} picks one
     * item per cell by what the buffer and the aisle hold. A crafting recipe must then be a recipe of the server's,
     * which also says the result; anything else keeps the client's result and counts. With any refusal the slot stays as
     * it was. Nothing moves and nothing is ordered: a pattern is ghost items. A cell the viewer says is one item tag is
     * written as an "is tagged" Attribute Filter where {@link RecipeTagCells#filterFor} allows it (ADR-082).
     */
    public LayResult lay(Player player, ProductionPatternLayPayload payload) {
        if (!mayEdit(player) || payload.pattern() < 0 || payload.pattern() >= contentHolder.patterns().size())
            return LayResult.NOT_A_RECIPE;
        // The fluid cells of a machine recipe (issue #55, ADR-089): only fluids this server has, flowing ones as their
        // source, the same fluid merged. A crafting recipe has none, and a client that names some there is ignored.
        List<FluidCell> fluids = new ArrayList<>(FluidCell.MAX_PER_PATTERN);
        if (!payload.crafting()) {
            Map<String, Integer> wanted = new LinkedHashMap<>();
            for (FluidCell cell : payload.fluids()) {
                Optional<String> valid = PatternFluids.validId(cell.fluid());
                if (valid.isEmpty())
                    return LayResult.UNKNOWN_FLUID;
                wanted.merge(valid.get(), cell.millibuckets(), Integer::sum);
            }
            // Two cells of one fluid add up; more than a cell may hold is no recipe (the viewer greys it out), not a
            // silent clamp.
            for (int mb : wanted.values()) {
                if (mb > FluidCell.MAX_MB)
                    return LayResult.NOT_A_RECIPE;
            }
            wanted.forEach((fluid, mb) -> fluids.add(FluidCell.sanitized(fluid, mb)));
        }
        // The fluid result of a machine recipe (issue #82, ADR-096): a fluid this server has, with a bucket (a Fluid
        // Intake takes nothing else back), never beside an item result and never one of the recipe's own fluids.
        Optional<FluidCell> fluidResult = Optional.empty();
        if (!payload.crafting() && payload.fluidResult().isPresent()) {
            if (payload.result().isPresent())
                return LayResult.MIXED_RESULT;
            Optional<String> valid = PatternFluids.validId(payload.fluidResult().get().fluid());
            if (valid.isEmpty())
                return LayResult.UNKNOWN_FLUID;
            if (!FluidResults.canReturnThroughIntake(valid.get()))
                return LayResult.FLUID_NO_BUCKET;
            if (fluids.stream().anyMatch(cell -> cell.fluid().equals(valid.get())))
                return LayResult.MAKES_ITS_INGREDIENT;
            fluidResult = Optional.of(FluidCell.sanitized(valid.get(), payload.fluidResult().get().millibuckets()));
        }
        CraftGrid<ItemKey> picked = IngredientPicker.pick(payload.cells(), TerminalCraftLay.supply(bufferHandler,
                bufferSlots, WarehouseRegistry.findController(contentHolder.getLevel(), contentHolder.getBlockPos())));
        List<ItemKey> cells = new ArrayList<>(CraftGrid.SIZE);
        for (int cell = 0; cell < CraftGrid.SIZE; cell++)
            cells.add(picked.cell(cell).orElse(null));
        CrafterGrid<ItemKey> grid = CrafterGrid.ofNullable(cells);
        if (grid.isEmpty() && fluids.isEmpty())
            return LayResult.NOT_A_RECIPE;
        ItemKey result;
        int resultCount;
        List<Integer> counts;
        if (fluidResult.isPresent()) {
            // No item comes out; a tag cell is only kept from holding the fluid's own bucket.
            result = FluidResults.bucketOf(fluidResult.get().fluid()).orElseThrow();
            resultCount = ProductionEntry.MIN_COUNT;
            counts = payload.counts();
        } else if (payload.crafting()) {
            Optional<ItemStack> made = CrafterRecipeCheck.makes(contentHolder.getLevel(), grid);
            if (made.isEmpty())
                return LayResult.NOT_A_RECIPE;
            result = ItemKey.of(made.get());
            resultCount = made.get().getCount();
            counts = Collections.nCopies(CraftGrid.SIZE, ProductionEntry.MIN_COUNT);
        } else {
            result = payload.result().orElseThrow().key();
            resultCount = payload.result().orElseThrow().count();
            counts = payload.counts();
        }
        if (fluidResult.isEmpty() && cells.contains(result))
            return LayResult.MAKES_ITS_INGREDIENT;
        // A cell whose ingredient is one item tag becomes an "is tagged" Attribute Filter (ADR-082, owner decision 3),
        // decided after the concrete grid said what it makes. A tag that is unknown here, does not hold the picked item
        // or holds the result leaves the cell exact: that is never a refusal.
        // Only a tag the server's own copy of the named recipe has as an ingredient: the client cannot tell a tag from a
        // list of items that equals it (RecipeTagCells), and a list stays exact.
        Set<TagKey<Item>> recipeTags = payload.recipe()
                .flatMap(id -> CrafterRecipeCheck.ingredientsOf(contentHolder.getLevel(), id))
                .map(RecipeTagCells::recipeTags).orElse(Set.of());
        boolean[] filterCells = new boolean[CraftGrid.SIZE];
        List<ItemKey> written = new ArrayList<>(cells);
        for (int cell = 0; cell < CraftGrid.SIZE; cell++) {
            ItemKey chosen = cells.get(cell);
            Optional<ResourceLocation> tag = payload.tags().get(cell);
            if (chosen == null || tag.isEmpty() || !recipeTags.contains(TagKey.create(Registries.ITEM, tag.get())))
                continue;
            Optional<ItemKey> filter = RecipeTagCells.filterFor(tag.get(), chosen, result);
            if (filter.isPresent()) {
                written.set(cell, filter.get());
                filterCells[cell] = true;
            }
        }
        contentHolder.writePattern(payload.pattern(), CrafterGrid.ofNullable(written), filterCells, counts,
                fluidResult.isPresent() ? Optional.empty() : Optional.of(result), resultCount, fluids, fluidResult);
        markDirty();
        return LayResult.LAID;
    }

    private boolean takeLayBudget() {
        long now = gameTime();
        if (now == layBudgetGameTime)
            return false;
        layBudgetGameTime = now;
        return true;
    }

    /** What became of a recipe viewer's lay. */
    public enum LayResult {
        LAID, NOT_A_RECIPE, MAKES_ITS_INGREDIENT,
        /** A fluid cell names a fluid this server does not have (appended, issue #55). */
        UNKNOWN_FLUID,
        /** The fluid result has no bucket, so no Fluid Intake could take it back (appended, issue #82). */
        FLUID_NO_BUCKET,
        /** An item result and a fluid result at once (appended, issue #82); a pattern makes one thing. */
        MIXED_RESULT
    }

    /**
     * Server: the resume of a {@code ProductionResumePayload}, resolved the same way (M20, issue #4, ADR-032): a player
     * clicked the stopped row of a station's screen and says the machine behind it is worth another batch.
     * <p>
     * <b>The payload names nothing</b> but the menu it came from, and that is deliberate: what may be resumed is decided
     * entirely by the patterns of the station this menu belongs to
     * ({@link WarehouseProductionBlockEntity#resumeStoppedProducts()}), so no crafted payload can lift the stop of an item
     * this machine does not make, and none can name an item at all. The player is told what was lifted and what it cost,
     * exactly as a sneak-click on the block tells them.
     *
     * @return whether anything was resumed; empty when the player has no such menu open or the budget is spent
     */
    public static Optional<Boolean> submitResume(@Nullable Player player, int containerId) {
        ProductionMenu menu = resolve(player, containerId);
        if (menu == null)
            return Optional.empty();
        return Optional.of(menu.resume(player));
    }

    /**
     * Server: the action of a {@code ProductionSelectorPayload} (ADR-085, design §13), resolved like every edit of this
     * menu. {@code SWITCH_OFF} switches the station's Recipe Selector (or its recipe slips) off, which the station
     * refuses while an order of it is engaged; the player is told either way.
     *
     * @return whether the station changed; empty when the player has no such menu open or the budget is spent
     */
    public static Optional<Boolean> submitSelector(@Nullable Player player, int containerId,
            ProductionSelectorPayload.Action action) {
        ProductionMenu menu = resolve(player, containerId);
        if (menu == null || action == null)
            return Optional.empty();
        return Optional.of(menu.selector(player, action));
    }

    /** Server: switches the station's selector off, if it may be (design §3.3). */
    private boolean selector(Player player, ProductionSelectorPayload.Action action) {
        if (action != ProductionSelectorPayload.Action.SWITCH_OFF || !mayEdit(player)
                || !player.mayInteract(contentHolder.getLevel(), contentHolder.getBlockPos()))
            return false;
        SelectorMode before = contentHolder.selectorMode();
        WarehouseProductionBlockEntity.SelectorSwitchOff outcome = contentHolder.switchSelectorOff();
        String message = switch (outcome) {
            case SWITCHED_OFF -> before == SelectorMode.SLIPS ? WareworksLang.SELECTOR_SLIPS_OFF
                    : WareworksLang.SELECTOR_SWITCHED_OFF;
            case REFUSED_ENGAGED -> WareworksLang.SELECTOR_REFUSED_ENGAGED;
            case REFUSED_HOLD -> WareworksLang.SELECTOR_REFUSED_HOLD;
            default -> null;
        };
        if (message != null)
            player.displayClientMessage(WareworksLang.translateDirect(message), true);
        markDirty();
        return outcome == WarehouseProductionBlockEntity.SelectorSwitchOff.SWITCHED_OFF;
    }

    /** Server: cancels a production order of this station. */
    private boolean cancel(Player player, UUID orderId) {
        if (!mayEdit(player))
            return false;
        Level level = contentHolder.getLevel();
        BlockPos pos = contentHolder.getBlockPos();
        Optional<WarehouseControllerBlockEntity> controller = WarehouseRegistry.findController(level, pos);
        if (controller.isEmpty())
            return false;
        boolean atThisStation = controller.get().productionOrdersAt(pos).stream()
                .anyMatch(order -> order.id().equals(orderId));
        if (!atThisStation)
            return false;
        boolean cancelled = controller.get().cancelProductionOrder(orderId).isPresent();
        if (cancelled)
            markDirty();
        return cancelled;
    }

    /**
     * Server: lifts the safety stop of everything this station's patterns make and tells {@code player} about it. The
     * reach check is the one every edit of this menu goes through, so a player who has walked away resumes nothing.
     */
    private boolean resume(Player player) {
        if (!mayEdit(player))
            return false;
        // The Resume button also releases a Recipe Selector hold (ADR-085, design §8).
        boolean held = contentHolder.releaseSelectorHold(player);
        List<StoppedProduct> resumed = contentHolder.resumeStoppedProducts();
        if (!held || !resumed.isEmpty())
            WarehouseProductionBlockEntity.tellResumed(player, resumed);
        if (resumed.isEmpty() && !held)
            return false;
        markDirty();
        return true;
    }

    private boolean mayEdit(Player player) {
        return contentHolder != null && !contentHolder.isRemoved() && contentHolder.getLevel() != null
                && contentHolder.canPlayerUse(player);
    }

    /** Server: push the new state with the next tick instead of waiting for the interval. */
    public void markDirty() {
        pushPending = true;
    }

    private boolean takeEditBudget() {
        long now = gameTime();
        if (now != editBudgetGameTime) {
            editBudgetGameTime = now;
            editsThisTick = 0;
        }
        return ++editsThisTick <= MAX_EDITS_PER_TICK;
    }

    // --- sync ----------------------------------------------------------------------------------------------------

    /**
     * Pushes the patterns and orders to the player who has this menu open, at most once per game tick and at most
     * every {@value #REFRESH_INTERVAL_TICKS} ticks unless an edit marked the menu dirty. Nothing is sent while nothing
     * changed. The two early returns are the terminal's, for the same reasons.
     */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (layout == null || contentHolder == null || contentHolder.isRemoved())
            return;
        if (!(player instanceof ServerPlayer serverPlayer) || serverPlayer.containerMenu != this)
            return;
        Level level = contentHolder.getLevel();
        if (level == null)
            return;
        long now = level.getGameTime();
        if (now == lastPushGameTime)
            return;
        boolean due = pushPending || lastPushGameTime == NEVER || now < lastPushGameTime
                || now - lastPushGameTime >= REFRESH_INTERVAL_TICKS;
        if (!due)
            return;
        lastPushGameTime = now;
        pushPending = false;
        ProductionScreenState state = screenState();
        if (state.equals(lastState))
            return;
        lastState = state;
        PacketDistributor.sendToPlayer(serverPlayer, new ProductionScreenPayload(containerId, state));
    }

    /**
     * Server: the patterns of the station, the production orders running at it and what the safety stop is holding of its
     * products — exactly what the next push would carry. Public so that a test can read what a player would see without
     * a network round trip, the way the keeper's own screen state is reachable.
     */
    public ProductionScreenState screenState() {
        ProductionPatterns patterns = contentHolder.patterns();
        List<ProductionScreenState.PatternView> views = new ArrayList<>(patterns.size());
        for (int pattern = 0; pattern < patterns.size(); pattern++) {
            int slot = pattern;
            List<ProductionScreenState.EntryView> entries = new ArrayList<>(ProductionPatterns.ENTRIES_PER_PATTERN);
            for (int entry = 0; entry < ProductionPatterns.ENTRIES_PER_PATTERN; entry++) {
                int index = entry;
                patterns.keyAt(slot, index).ifPresent(key -> entries.add(new ProductionScreenState.EntryView(index,
                        key, patterns.countAt(slot, index), patterns.isFilterAt(slot, index))));
            }
            views.add(new ProductionScreenState.PatternView(entries, patterns.fluidCells(slot),
                    patterns.fluidResultAt(slot)));
        }
        List<ProductionScreenState.OrderView> orders = List.of();
        List<StoppedProduct> stopped = List.of();
        List<ProductionScreenState.ChoiceView> choices = List.of();
        Optional<SelectorWait> selectorFault = Optional.empty();
        boolean selectorEngaged = false;
        BlockPos pos = contentHolder.getBlockPos();
        Optional<WarehouseControllerBlockEntity> controller =
                WarehouseRegistry.findController(contentHolder.getLevel(), pos);
        if (controller.isPresent()) {
            // The rows are built by the controller, so this screen and the terminal's cannot disagree about a chain
            // (M20, ADR-032): plan, depth, station address and the blocked state all come from the one place that owns
            // the orders. The station keeps the oldest of its own orders, which is its backlog.
            List<ProductionOrder<ItemKey, RackPosition>> at = controller.get().productionOrdersAt(pos);
            orders = controller.get().productionOrderViews(
                    at.subList(0, Math.min(at.size(), ProductionScreenState.MAX_ORDERS)));
            // What the safety stop is holding of this station's own products (M20): the same answer its goggles and its
            // block state are built from, so a player cannot be told one thing by the block and another by its screen.
            stopped = contentHolder.stoppedProducts(controller.get());
            // What each filter cell would take right now (ADR-082), ranked as an order would pick it.
            choices = controller.get().choiceViews(contentHolder);
            // The Recipe Selector's fault and whether switching it off would be refused (ADR-085): the gate's own facts.
            if (contentHolder.selectorMode().selects()) {
                selectorFault = controller.get().selectorFault(pos);
                selectorEngaged = controller.get().selectorStationEngaged(pos);
            }
        } else {
            choices = choicesWithoutAisle(patterns, contentHolder.getLevel());
        }
        // The crafting recipe check of every slot while a Crafter Feeder is attached (issue #34, ADR-067): the same
        // cached answer the station filters its planner patterns with, so the screen's red slot is exactly a slot the
        // warehouse never orders.
        boolean feeder = contentHolder.attachedFeeder().isPresent();
        List<ProductionScreenState.PatternCheckView> checks = new ArrayList<>(patterns.size());
        if (feeder) {
            for (CrafterRecipeCheck.Result check : contentHolder.crafterChecks())
                checks.add(new ProductionScreenState.PatternCheckView(check.check(), check.recipeResult()
                        .map(made -> new ProductionScreenState.EntryView(ProductionPatterns.RESULT_ENTRY,
                                ItemKey.of(made), made.getCount()))));
        }
        return new ProductionScreenState(views, orders, stopped, feeder, checks, choices,
                selectorView(selectorFault, selectorEngaged), selectorChecks(patterns.size()));
    }

    /** The station's Recipe Selector as its screen shows it (ADR-085), {@code NONE} for a station without one. */
    private ProductionScreenState.SelectorView selectorView(
            Optional<SelectorWait> fault, boolean engaged) {
        WarehouseProductionBlockEntity station = contentHolder;
        if (!station.selectorMode().selects())
            return ProductionScreenState.SelectorView.NONE;
        Optional<SelectorHold> hold = station.selectorHold();
        Optional<ItemKey> holdItem = hold.flatMap(found -> found.unexpected().or(() -> Optional.of(found.result())));
        // A hold about the result of a fluid line names its fluid, not the bucket the line is set to (issue #91, R8).
        Optional<String> holdFluid = hold.filter(found -> found.unexpected().isEmpty())
                .filter(found -> station.selection().filter(found.result()::equals).isPresent())
                .flatMap(found -> station.selectionFluid());
        return new ProductionScreenState.SelectorView(station.selectorMode(), station.selection(),
                station.selectorEpoch(), hold.map(SelectorHold::cause), holdItem, fault, station.linkedSelector(),
                station.selectorMachineKind(), station.selectorReturnInput(), station.selectorSlipsTrusted(), engaged,
                station.selectionFluid(), holdFluid, station.selectorFluidReturn(),
                station.fluidPatternsWithoutReturn());
    }

    /**
     * The Recipe Selector check of every slot (ADR-085, design §10): the same cached verdicts the station drops its
     * planner patterns with, so a red slot is exactly a slot the warehouse never orders. Empty for a station whose
     * machine is not known.
     */
    private List<Optional<SelectorRecipeCheck.Verdict>> selectorChecks(int slots) {
        if (!contentHolder.selectorMode().selects() || contentHolder.selectorMachineKind().isEmpty())
            return List.of();
        List<Optional<SelectorRecipeCheck.Verdict>> checks = new ArrayList<>(slots);
        for (int slot = 0; slot < slots; slot++)
            checks.add(contentHolder.selectorCheck(slot));
        return checks;
    }

    /**
     * The filter views of a station no warehouse is behind (ADR-082): no stock to match, so each filter is drawn as the
     * first item it names.
     */
    private List<ProductionScreenState.ChoiceView> choicesWithoutAisle(ProductionPatterns patterns, Level level) {
        List<ProductionScreenState.ChoiceView> views = new ArrayList<>();
        boolean feeder = contentHolder.attachedFeeder().isPresent();
        for (int slot = 0; slot < patterns.size(); slot++) {
            for (var group : patterns.filterGroups(slot).entrySet()) {
                if (views.size() >= ProductionScreenState.MAX_CHOICE_VIEWS)
                    return views;
                ItemKey filter = group.getKey();
                views.add(new ProductionScreenState.ChoiceView(slot, filter,
                        PatternFilterCells.examples(filter, level).stream().findFirst(), List.of(), 0, false,
                        PatternFilterCells.denies(filter), feeder, group.getValue()));
            }
        }
        return views;
    }

    private long gameTime() {
        Level level = contentHolder == null ? null : contentHolder.getLevel();
        return level == null ? NEVER : level.getGameTime();
    }

    /** A buffer slot: the player may take items out, but nothing can be put in. */
    private static final class BufferSlot extends SlotItemHandler {
        private BufferSlot(IItemHandler handler, int index, int x, int y) {
            super(handler, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }
    }
}
