package dev.wareworks.content.station;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.FluidMakeRefusal;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseRegistry;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneTankContent;
import dev.wareworks.content.fluid.CraneFluidPort;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidDemandStation;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.SingleFluidBuffer;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.port.FluidAmountSteps;
import dev.wareworks.core.port.FluidOutputDemand;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

/**
 * Block entity of the fluid output (issue #77, ADR-094): the fluid counterpart of the warehouse output. Each rising
 * redstone edge orders the amount set on its box ({@link FluidAmountBehaviour}) of the fluid its filter names
 * ({@link FluidOutputFilterBehaviour}); a crane with a Crane Fluid Tank pours it into the <b>released</b> tank, and the
 * player's pump draws it off on any face but the aisle. An optional <b>stock</b> tank (a Crane Fluid Tank fitted into
 * the output with a click, taken out again with a wrench) keeps fluid of the filter ready, so a pulse is served at once.
 * <p>
 * <b>The buffers are the only truth.</b> The two tanks are {@link SingleFluidBuffer}s; the block keeps only what pulses
 * ordered and the released tank has not received yet ({@link #pendingMb()}). All arithmetic is the pure
 * {@link FluidOutputDemand}, over a {@link FluidOutputDemand.View} built from the buffers on every call. The only fluid
 * the block moves by itself is stock into the released tank: on a pulse, and when the player's pump frees room while
 * pulses still wait ({@code settle}). While either tank holds a fluid other than the filter's
 * ({@link FluidOutputDemand#needsReclaim}) nothing moves at all, so old fluid never reaches the player's pipes.
 * <p>
 * <b>The demand id.</b> The output orders under a saved {@link #demandId()}: a crane delivery carries it as its request,
 * and the warehouse's pour ledger names the output's line by it. Every change that lowers what the output wants (a
 * filter change, the stock tank taken out) renews it ({@link #renewDemand()}), which cancels every crane job
 * working for the old one, so a carrying crane pours back into a bay rather than waiting here. The controller knows the
 * live ids ({@code WarehouseControllerBlockEntity#setFluidDemand}); the output registers its id when it loads.
 * <p>
 * <b>Capabilities.</b> {@code FluidHandler.BLOCK} answers the released tank's drain-only view on every face but the
 * aisle (a pipe never reaches the stock), a read-only view over both tanks for a {@code null} query (a fluid census
 * sees them, nothing moves them) and nothing at the aisle. No item capability.
 * <p>
 * <b>Crane.</b> {@link #cranePour} takes only the filter fluid and only what pending pulses and the stock's room ask
 * for; {@link #craneDrain} hands back fluid for a reclaim (released first, then stock) and refuses the current filter
 * fluid, so a reclaim planned before the filter was set back to that fluid picks nothing.
 * <p>
 * <b>Loss and copies.</b> Breaking the block loses the released tank with one log line naming fluid and millibuckets; a fitted
 * stock tank drops as one item keeping the stock's fluid.
 * {@link #clearContent()} empties both tanks and the pending pulses. Tanks, pending pulses and the demand id are read
 * only from a full save: a schematic print onto a standing output keeps them, and {@code writeSafe} carries only the
 * filter and the amount.
 */
public class FluidOutputBlockEntity extends WarehouseStationBlockEntity implements FluidDemandStation {
    /** NBT key of the released tank (full saves and the client packet). */
    public static final String RELEASED_TANK_TAG = "ReleasedTank";
    /** NBT key of the stock tank (full saves and the client packet). */
    public static final String STOCK_TANK_TAG = "StockTank";
    /** NBT key of what pulses ordered and the released tank has not received yet. */
    public static final String PENDING_TAG = "PendingMb";
    /** NBT key of the output's demand id (full saves only). */
    public static final String DEMAND_TAG = "DemandId";
    /** Client packet only: whether a stock tank is fitted. */
    public static final String STOCK_FITTED_TAG = "StockFitted";
    /** NBT key of the fitted Crane Fluid Tank (full saves only, written only while one is fitted). */
    public static final String FITTED_TANK_TAG = "FittedTank";
    /** Client packet only: what crane trips carry to this output right now. */
    public static final String IN_FLIGHT_TAG = "InFlightMb";
    /** NBT key of the fluid goggle data in client packets. */
    public static final String FLUID_SUMMARY_TAG = "FluidGoggleSummary";
    /** What the released tank holds. */
    public static final int RELEASED_CAPACITY = FluidOutputDemand.RELEASED_MB;
    /** What the stock tank holds. */
    public static final int STOCK_CAPACITY = FluidOutputDemand.STOCK_MB;

    private final SingleFluidBuffer released;
    private final SingleFluidBuffer stock;
    private final IFluidHandler bothTanks = new BothTanksView();
    /** Assigned in {@link #addBehaviours}, which {@code SmartBlockEntity} calls from its constructor: no initializer. */
    private FluidOutputFilterBehaviour filter;
    /** Assigned in {@link #addBehaviours}: no initializer. */
    private FluidAmountBehaviour amount;

    /**
     * The Crane Fluid Tank fitted as the stock tank (count 1, without its fluid, which is {@link #stock}), or
     * {@link ItemStack#EMPTY}. On clients a plain tank stands in for it while one is fitted.
     */
    private ItemStack fittedTank = ItemStack.EMPTY;
    private int pendingMb;
    private UUID demandId = UUID.randomUUID();
    /** True while the block itself moves fluid, so a tank's change callback does not settle in the middle of it. */
    private boolean moving;
    /** The fluid the warehouse was last told the released tank holds: only a change notifies. */
    private Optional<FluidKey> notifiedFluid = Optional.empty();
    /**
     * The filter fluid the pulses and the demand id belong to. Create runs the filter callback on every accepted set,
     * the same bucket clicked again or a clipboard paste of the same filter included; only a set that really changes
     * this fluid drops the pulses ({@link #applyFilterFluid()}).
     */
    private Optional<FluidKey> appliedFilterFluid = Optional.empty();
    /**
     * The filter fluid's name the label renderer drew last on each face ({@code Direction#get3DDataValue} index), for
     * the visual harness; {@code null} until {@link #forgetDrawnLabels()} is called, so a normal client records nothing.
     * Render thread only.
     */
    @Nullable
    private String[] drawnLabels;
    /** Server: what crane trips carry here as of the last goggle look; client: as synced. */
    private long inFlightMb;
    private FluidStationGoggleSummary fluidSummary = FluidStationGoggleSummary.NONE;

    public FluidOutputBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state, StationBuffer.MIN_SLOTS);
        released = new SingleFluidBuffer(RELEASED_CAPACITY, this::onReleasedChanged);
        stock = new SingleFluidBuffer(STOCK_CAPACITY, this::onStockChanged);
    }

    /** Registers the sided fluid views (listed in {@code WareworksCapabilities}); no item capability. */
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, WareworksBlockEntityTypes.FLUID_OUTPUT.get(),
                (be, side) -> be.fluidView(side));
    }

    /** The view a pipe at {@code side} sees: both tanks read-only for {@code null}, none at the aisle, drain-only. */
    @Nullable
    private IFluidHandler fluidView(@Nullable Direction side) {
        if (side == null)
            return bothTanks;
        return side == facing() ? null : released.drainOnlyView();
    }

    /** Rotated (wrench, structure placement): the aisle face moved, so a pipe's cached view may be the wrong one. */
    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        Direction before = facing();
        super.setBlockState(state);
        if (facing() != before && level != null)
            invalidateCapabilities();
    }

    /**
     * The amount box and the filter slot share the player's faces, one above the other ({@link FluidAmountValueBox});
     * their hit spheres do not overlap, so the order here decides nothing.
     */
    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        amount = new FluidAmountBehaviour(this, FluidAmountValueBox.amount());
        behaviours.add(amount);
        filter = new FluidOutputFilterBehaviour(this, FluidAmountValueBox.filter());
        filter.withCallback(stack -> applyFilterFluid());
        filter.withMakeFluidCallback(this::onMakeFluidChanged);
        behaviours.add(filter);
    }

    @Override
    public LocationKind locationKind() {
        return LocationKind.FLUID_OUTPUT;
    }

    /** No item capability; the base class's buffer stays empty. */
    @Override
    public IItemHandler externalHandler() {
        return EmptyItemHandler.INSTANCE;
    }

    // --- state ----------------------------------------------------------------------------------------------------

    /** The released tank: what the player's pump draws from. */
    public SingleFluidBuffer released() {
        return released;
    }

    /** The stock tank; it holds nothing while no Crane Fluid Tank is fitted. */
    public SingleFluidBuffer stock() {
        return stock;
    }

    /** Whether a Crane Fluid Tank is fitted as the stock tank. */
    public boolean stockFitted() {
        return !fittedTank.isEmpty();
    }

    /**
     * The fitted Crane Fluid Tank as a plain item without its fluid (the fluid is the stock tank's, which a fluid census
     * reads through the {@code null} view), or {@link ItemStack#EMPTY}: what an item census counts. Read it, never
     * change it.
     */
    public ItemStack fittedTankItem() {
        return fittedTank;
    }

    public FluidOutputFilterBehaviour filterBehaviour() {
        return filter;
    }

    public FluidAmountBehaviour amountBehaviour() {
        return amount;
    }

    /** Starts recording which filter fluid names the label renderer draws, and clears what it drew; render thread. */
    public void forgetDrawnLabels() {
        drawnLabels = new String[Direction.values().length];
    }

    /** Records that the renderer just drew {@code text} on {@code face}; a no-op unless the harness asked for it. */
    public void recordDrawnLabel(Direction face, String text) {
        if (drawnLabels != null)
            drawnLabels[face.get3DDataValue()] = text;
    }

    /** The name last drawn on {@code face} since {@link #forgetDrawnLabels()}, or {@code null} if none. */
    @Nullable
    public String drawnLabel(Direction face) {
        return drawnLabels == null ? null : drawnLabels[face.get3DDataValue()];
    }

    /** Stops recording the drawn labels. */
    public void stopDrawnLabels() {
        drawnLabels = null;
    }

    /** The fluid the filter names; empty without a filter. */
    public Optional<FluidKey> filterFluid() {
        return filter == null ? Optional.empty() : filter.filterFluid();
    }

    /** The amount one pulse orders, in millibuckets. */
    public int amountMb() {
        return amount == null ? FluidAmountSteps.DEFAULT_MB : amount.amountMb();
    }

    /** The filter fluid: what the output asks the cranes for. */
    @Override
    public Optional<FluidKey> demandFluid() {
        return filterFluid();
    }

    @Override
    public BlockPos stationPos() {
        return worldPosition;
    }

    /** What pulses ordered and the released tank has not received yet. */
    @Override
    public int pendingMb() {
        return pendingMb;
    }

    /** The id the output orders under; renewed whenever it comes to want less. */
    @Override
    public UUID demandId() {
        return demandId;
    }

    /** What the output holds and owes right now, read from its buffers. */
    public FluidOutputDemand.View<FluidKey> view() {
        return new FluidOutputDemand.View<>(pendingMb, filterFluid(), released.fluid(), released.millibuckets(),
                stock.fluid(), stock.millibuckets(), stockFitted());
    }

    /** The stock tank's room ({@link FluidOutputDemand#stockRefillMb}), 0 without a fitted tank. */
    @Override
    public int refillMb() {
        return (int) FluidOutputDemand.stockRefillMb(view());
    }

    /** {@link FluidOutputDemand#pourRoom}: the pending amount up to the released room, plus the stock's room. */
    @Override
    public int pourRoomMb() {
        return (int) FluidOutputDemand.pourRoom(view());
    }

    /**
     * The old fluid a reclaim trip takes back: the released tank's fluid when it is not the filter fluid, else
     * the stock's; empty while nothing must go back.
     */
    @Override
    public Optional<FluidKey> reclaimFluid() {
        Optional<FluidKey> filterFluid = filterFluid();
        if (!released.isEmpty() && !released.fluid().equals(filterFluid))
            return released.fluid();
        if (stockFitted() && !stock.isEmpty() && !stock.fluid().equals(filterFluid))
            return stock.fluid();
        return Optional.empty();
    }

    /** What the output holds of {@code fluid} in both tanks (the stock only while fitted). */
    @Override
    public int heldMb(FluidKey fluid) {
        int held = released.fluid().filter(fluid::equals).isPresent() ? released.millibuckets() : 0;
        if (stockFitted() && stock.fluid().filter(fluid::equals).isPresent())
            held += stock.millibuckets();
        return held;
    }

    // --- the stock tank -------------------------------------------------------------------------------------------

    /**
     * Why {@code tank} may not be fitted as the stock tank, or empty when it may: one is fitted already, it holds a
     * fluid that is not the filter's, or (without a filter) a fluid the output cannot ask for. Runs on both sides; the
     * client knows the filter and whether a tank is fitted.
     */
    public Optional<Component> tankRefusal(ItemStack tank) {
        if (stockFitted())
            return Optional.of(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_TANK_ALREADY_FITTED));
        Optional<CraneTankContent> content = CraneFluidTankItem.content(tank);
        if (content.isEmpty())
            return Optional.empty();
        Optional<FluidKey> fluid = content.get().fluidKey();
        Component name = fluid.map(FluidKey::hoverName)
                .orElseGet(() -> Component.literal(content.get().fluid().toString()));
        Optional<FluidKey> filterFluid = filterFluid();
        if (filterFluid.isPresent()) {
            return fluid.equals(filterFluid) ? Optional.empty()
                    : Optional.of(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_TANK_WRONG_FLUID, name,
                            filterFluid.get().hoverName()));
        }
        return fluid.filter(FluidOutputFilterBehaviour::acceptsFluid).isPresent() ? Optional.empty()
                : Optional.of(WareworksLang.translateDirect(WareworksLang.FLUID_OUTPUT_TANK_UNUSABLE, name));
    }

    /**
     * Server: fits one item of {@code tank} as the stock tank ({@code CraneUpgrades#fit} checked the protection). Its
     * fluid moves into the stock; without a filter that fluid sets the filter to its bucket. The fitted stack keeps no
     * fluid itself, so no census counts the stock twice. The player's hand loses one item unless they have infinite
     * materials.
     *
     * @return {@link InteractionResult#FAIL} when {@link #tankRefusal} refuses it (nothing changes), else
     *         {@link InteractionResult#SUCCESS}
     */
    public InteractionResult fitTank(ItemStack tank, @Nullable Player player) {
        if (level == null || level.isClientSide || !(tank.getItem() instanceof CraneFluidTankItem)
                || tankRefusal(tank).isPresent())
            return InteractionResult.FAIL;
        Optional<CraneTankContent> content = CraneFluidTankItem.content(tank);
        Optional<FluidKey> fluid = content.flatMap(CraneTankContent::fluidKey);
        int mb = content.map(CraneTankContent::millibuckets).orElse(0);
        fittedTank = CraneFluidTankItem.setContent(tank.copyWithCount(1), Optional.empty(), 0);
        stock.set(fluid, mb);
        if (player == null || !player.hasInfiniteMaterials())
            tank.shrink(1);
        // Without a filter the tank's fluid names it: the filter callback renews the demand as for any new filter.
        if (fluid.isPresent() && mb > 0 && filterFluid().isEmpty())
            filter.setFilter(new ItemStack(fluid.get().getFluid().getBucket()));
        settle();
        stateChanged();
        return InteractionResult.SUCCESS;
    }

    /**
     * Server: takes the fitted tank out as one item keeping the stock's fluid, or {@link ItemStack#EMPTY} without one.
     * The output now wants less, so it orders under a fresh demand id ({@link #renewDemandKeepingPending()}): a crane
     * carrying a refill pours it back into a bay. Pending pulses stay, and so do the production orders made for them.
     */
    public ItemStack takeTank() {
        if (fittedTank.isEmpty() || level == null || level.isClientSide)
            return ItemStack.EMPTY;
        ItemStack taken = CraneFluidTankItem.setContent(fittedTank.copy(), stock.fluid(), stock.millibuckets());
        fittedTank = ItemStack.EMPTY;
        stock.clear();
        renewDemandKeepingPending();
        stateChanged();
        return taken;
    }

    /**
     * Server: puts back a tank {@link #takeTank()} just took out (a sneaking wrench whose break another mod cancelled).
     * Unlike {@link #fitTank} it refuses nothing, shrinks nothing and leaves the filter alone: the stock gets exactly
     * the item's fluid again, even old fluid that a reclaim still has to take back, so nothing is lost.
     */
    void restoreTank(ItemStack tank) {
        if (level == null || level.isClientSide || !(tank.getItem() instanceof CraneFluidTankItem))
            return;
        Optional<CraneTankContent> content = CraneFluidTankItem.content(tank);
        fittedTank = CraneFluidTankItem.setContent(tank.copyWithCount(1), Optional.empty(), 0);
        stock.set(content.flatMap(CraneTankContent::fluidKey), content.map(CraneTankContent::millibuckets).orElse(0));
        renewDemandKeepingPending();
        stateChanged();
    }

    /** GameTests only (issue #84): {@link #restoreTank}, which the block calls from its own package. */
    public void restoreTankForTest(ItemStack tank) {
        restoreTank(tank);
    }

    /** Whether old fluid must go back into storage before anything moves ({@link FluidOutputDemand#needsReclaim}). */
    @Override
    public boolean needsReclaim() {
        return FluidOutputDemand.needsReclaim(view());
    }

    // --- redstone -------------------------------------------------------------------------------------------------

    /**
     * Server: the stored signal changed ({@link FluidOutputBlock}). A rising edge orders {@link #amountMb()}: stock of
     * the filter fluid moves into the released tank at once, the rest becomes pending, capped at the configured number
     * of open requests per output times the amount (a pulse already counted is never taken back).
     */
    public void onRedstoneChanged(boolean powered) {
        if (!powered || level == null || level.isClientSide)
            return;
        FluidOutputDemand.Pulse pulse = FluidOutputDemand.pulse(view(), amountMb(),
                WareworksConfig.maxOpenRequestsPerOutput());
        moveStockToReleased(pulse.stockToReleased());
        pendingMb = pulse.newPendingMb();
        stateChanged();
        // With "From stock, else make it" the warehouse weighs starting production on its next tick (issue #84).
        if (makesFluid() && pendingMb > 0)
            controller().ifPresent(controller -> controller.onFluidOutputPulse(demandId));
    }

    // --- the crane ------------------------------------------------------------------------------------------------

    /**
     * {@link CraneFluidPort}: a reclaim takes old fluid back, released first, then stock. The current filter fluid is
     * refused: the player wants it, and a reclaim planned before the filter was set back to it picks nothing.
     */
    @Override
    public int craneDrain(FluidKey fluid, int maxMb, boolean simulate) {
        if (maxMb < 1 || filterFluid().filter(fluid::equals).isPresent())
            return 0;
        moving = true;
        int drained;
        try {
            drained = released.drain(fluid, maxMb, simulate);
            if (stockFitted() && drained < maxMb)
                drained += stock.drain(fluid, maxMb - drained, simulate);
        } finally {
            moving = false;
        }
        if (!simulate && drained > 0) {
            // The last reclaim drain ends the reclaim: pulses counted meanwhile are served from the stock at once.
            settle();
            stateChanged();
        }
        return drained;
    }

    /**
     * {@link CraneFluidPort}: only the filter fluid, and nothing while old fluid waits for a reclaim. The pour fills the
     * released tank up to the pending pulses and its room (only that lowers the pending amount), the rest goes into the
     * stock up to its room ({@link FluidOutputDemand#pour}).
     */
    @Override
    public int cranePour(FluidKey fluid, int mb, boolean simulate) {
        if (mb < 1 || filterFluid().filter(fluid::equals).isEmpty())
            return 0;
        FluidOutputDemand.Split split = FluidOutputDemand.pour(view(), mb);
        if (split.total() == 0 || simulate)
            return split.total();
        moving = true;
        int intoReleased;
        int intoStock;
        try {
            intoReleased = released.fill(fluid, split.toReleased(), false);
            intoStock = stockFitted() ? stock.fill(fluid, split.toStock(), false) : 0;
        } finally {
            moving = false;
        }
        pendingMb = Math.max(0, split.newPendingMb() + (split.toReleased() - intoReleased));
        stateChanged();
        return intoReleased + intoStock;
    }

    /** {@link CraneFluidPort}: the output wants exactly its filter fluid. */
    @Override
    public boolean wantsFluid(FluidKey fluid) {
        return filterFluid().filter(fluid::equals).isPresent();
    }

    /**
     * {@link CraneFluidPort}: a delivery is still wanted while it serves the current demand id with the filter fluid,
     * no old fluid waits for a reclaim, and pulses still wait or there is room. A crane whose delivery this refuses
     * reroutes into a bay instead of waiting here.
     */
    @Override
    public boolean acceptsDelivery(UUID requestId, FluidKey fluid) {
        if (!demandId.equals(requestId) || !wantsFluid(fluid))
            return false;
        FluidOutputDemand.View<FluidKey> view = view();
        return !FluidOutputDemand.needsReclaim(view)
                && (view.pendingMb() > 0 || FluidOutputDemand.pourRoom(view) > 0);
    }

    // --- moves inside the block -----------------------------------------------------------------------------------

    /** Moves {@code mb} of the stock into the released tank; anything the released tank does not take stays. */
    private void moveStockToReleased(int mb) {
        if (mb < 1)
            return;
        Optional<FluidKey> fluid = stock.fluid();
        if (fluid.isEmpty())
            return;
        moving = true;
        try {
            int out = stock.drain(fluid.get(), mb, false);
            int in = released.fill(fluid.get(), out, false);
            if (in < out)
                stock.fill(fluid.get(), out - in, false);
        } finally {
            moving = false;
        }
    }

    /** The player's pump freed room: serve waiting pulses from the stock ({@link FluidOutputDemand#settle}). */
    private void settle() {
        if (level == null || level.isClientSide || pendingMb == 0)
            return;
        FluidOutputDemand.Settle settle = FluidOutputDemand.settle(view());
        if (settle.stockToReleased() == 0)
            return;
        moveStockToReleased(settle.stockToReleased());
        pendingMb = settle.newPendingMb();
        stateChanged();
    }

    private void onReleasedChanged() {
        setChanged();
        markSummaryDirty();
        if (!moving)
            settle();
        Optional<FluidKey> now = released.fluid();
        if (now.equals(notifiedFluid))
            return;
        notifiedFluid = now;
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.contentChanged(level, worldPosition);
    }

    private void onStockChanged() {
        setChanged();
        markSummaryDirty();
    }

    /**
     * Whether a pulse the stock cannot serve may start production of the filter fluid (issue #84, ADR-098): the option on
     * the filter slot's hold board, off by default.
     */
    @Override
    public boolean makesFluid() {
        return filter.makeFluid();
    }

    /**
     * Sets the option as the filter slot's hold board would (tests and harness steps; a player reaches it only through
     * the board or a clipboard).
     *
     * @return whether it changed
     */
    public boolean setMakesFluid(boolean on) {
        return filter.setMakeFluid(on);
    }

    /**
     * The option changed: saved, synced and told to the warehouse, whose next pass reads it. Nothing is cancelled when
     * it is turned off; orders already started run on.
     */
    private void onMakeFluidChanged() {
        stateChanged();
    }

    /** Pending pulses or the tanks changed for a reason the warehouse must hear about: saved, synced and told. */
    private void stateChanged() {
        setChanged();
        sendData();
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.contentChanged(level, worldPosition);
    }

    // --- the demand -----------------------------------------------------------------------------------------------

    /**
     * The filter was set (by a click, a clipboard paste or a load): only a different fluid, a cleared filter included,
     * counts as a filter change. Setting the same fluid again keeps the pulses and the demand.
     */
    private void applyFilterFluid() {
        Optional<FluidKey> now = filterFluid();
        boolean changed = !now.equals(appliedFilterFluid);
        appliedFilterFluid = now;
        if (changed)
            onFilterChanged();
    }

    /**
     * Server: the filter changed or was cleared. The old pulses are dropped and the demand id renewed, so a crane
     * carrying the old fluid pours it back into a bay; old fluid in the tanks then waits for a reclaim trip.
     */
    private void onFilterChanged() {
        if (level == null || level.isClientSide || isRemoved())
            return;
        pendingMb = 0;
        renewDemand();
        stateChanged();
    }

    /**
     * Server: the output now orders under a fresh id. The controller forgets the old one and cancels every crane job
     * working for it.
     */
    public void renewDemand() {
        UUID old = demandId;
        demandId = UUID.randomUUID();
        setChanged();
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.findController(level, worldPosition)
                    .ifPresent(controller -> controller.setFluidDemandAt(old, demandId, worldPosition));
    }

    /**
     * Server: like {@link #renewDemand()}, for a renewal that keeps the pending fluid (the stock tank taken out or put
     * back; issue #84, ADR-098 D8): the production orders started for the pending fluid are rebound to the new id
     * ({@link WarehouseControllerBlockEntity#rebindFluidDemandAt}), so they stay counted as made for this output and no
     * second order starts for the same fluid.
     */
    private void renewDemandKeepingPending() {
        UUID old = demandId;
        demandId = UUID.randomUUID();
        setChanged();
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.findController(level, worldPosition)
                    .ifPresent(controller -> controller.rebindFluidDemandAt(old, demandId, worldPosition));
    }

    private Optional<WarehouseControllerBlockEntity> controller() {
        if (level == null || level.isClientSide || isRemoved())
            return Optional.empty();
        return WarehouseRegistry.findController(level, worldPosition);
    }

    // --- lifecycle ------------------------------------------------------------------------------------------------

    /** Registers the saved demand id with the warehouse, so a delivery for it counts as live after a reload. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel)
            controller().ifPresent(c -> c.setFluidDemandAt(null, demandId, worldPosition));
        notifiedFluid = released.fluid();
    }

    /** Real removal (not a chunk unload): the demand is over, and a crane carrying for it pours back into a bay. */
    @Override
    public void remove() {
        super.remove();
        if (level instanceof ServerLevel)
            WarehouseRegistry.findController(level, worldPosition)
                    .ifPresent(controller -> controller.clearFluidDemand(demandId));
    }

    /**
     * Block broken or replaced (server): the released tank is lost with one log line, since a fluid has no drop form;
     * a fitted stock tank drops as one item keeping the stock's fluid (a sneaking wrench has already taken it out).
     */
    @Override
    public void destroy() {
        super.destroy();
        if (level == null || level.isClientSide)
            return;
        released.fluid().ifPresent(fluid ->
                // No section sign: Minecraft's log layout strips formatting codes.
                Wareworks.LOGGER.info("A fluid output at {} was broken holding {} mB of {} ready for pipes; a fluid "
                        + "has no drop form, so it is lost", worldPosition, released.millibuckets(), fluid));
        released.clear();
        if (!fittedTank.isEmpty()) {
            ItemStack dropped = CraneFluidTankItem.setContent(fittedTank.copy(), stock.fluid(), stock.millibuckets());
            fittedTank = ItemStack.EMPTY;
            stock.clear();
            Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), dropped);
        }
    }

    /**
     * Commands and structure placement empty both tanks and the pending pulses, without a word; the fitted tank was
     * copied or is deleted with the rest, so it must not drop either.
     */
    @Override
    public void clearContent() {
        super.clearContent();
        released.clear();
        stock.clear();
        fittedTank = ItemStack.EMPTY;
        pendingMb = 0;
        notifiedFluid = Optional.empty();
    }

    // --- goggles --------------------------------------------------------------------------------------------------

    public FluidStationGoggleSummary fluidSummary() {
        return fluidSummary;
    }

    /** What crane trips carry here, as of the last goggle look (server) or sync (client). */
    public long inFlightMb() {
        return inFlightMb;
    }

    @Override
    public void onGoggleObserved() {
        if (level == null || level.isClientSide || isVirtual() || isRemoved())
            return;
        Optional<WarehouseControllerBlockEntity> controller = controller();
        long carried = controller.map(c -> c.pourLedger().inFlight(demandId)).orElse(0L);
        // Being made is shown whatever the option (orders started while it was on run on); a refusal only while on.
        long making = controller.map(c -> c.fluidMakingMbFor(demandId)).orElse(0L);
        Optional<FluidMakeRefusal> refusal = makesFluid()
                ? controller.flatMap(c -> c.fluidMakeRefusalFor(demandId)) : Optional.empty();
        FluidStationGoggleSummary next = new FluidStationGoggleSummary("", waitReason()).withMaking(making,
                refusal.map(FluidMakeRefusal::outcome), refusal.flatMap(FluidMakeRefusal::about));
        if (carried != inFlightMb || !next.equals(fluidSummary)) {
            inFlightMb = carried;
            fluidSummary = next;
            markSummaryDirty();
        }
        super.onGoggleObserved();
    }

    /**
     * Why the output's pulses wait for a crane (issue #77): no crane with a tank, nothing in stock it may take, or no
     * room for a pour. Worked out by the warehouse when asked; empty while nothing waits.
     */
    protected Optional<NoJobReason> waitReason() {
        if (pendingMb == 0 && !needsReclaim())
            return Optional.empty();
        return controller().flatMap(controller -> controller.outputWaitReasonAt(worldPosition));
    }

    @Override
    protected String goggleHeaderKey() {
        return WareworksLang.GOGGLES_FLUID_OUTPUT;
    }

    /**
     * Header, aisle assignment, amount, the make option, filter, released tank, pending pulses, stock, why it waits, and
     * what is being made for it or why it cannot be made (issue #84).
     */
    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        WareworksLang.translate(goggleHeaderKey()).forGoggles(tooltip);
        summary().assignment().addGoggleLines(tooltip, misalignedHintKey(), 1);
        WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_AMOUNT,
                WareworksLang.number(amountMb()).style(ChatFormatting.GOLD)).style(ChatFormatting.GRAY)
                .forGoggles(tooltip, 1);
        if (makesFluid())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKES).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        Optional<FluidKey> filterFluid = filterFluid();
        if (filterFluid.isEmpty())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_NO_FILTER).style(ChatFormatting.GOLD)
                    .forGoggles(tooltip, 1);
        Optional<FluidKey> shownFluid = released.fluid().or(() -> filterFluid);
        shownFluid.ifPresent(fluid -> WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_RELEASED,
                fluid.hoverName(), WareworksLang.number(released.millibuckets()).style(ChatFormatting.GOLD),
                WareworksLang.number(RELEASED_CAPACITY)).style(ChatFormatting.GRAY).forGoggles(tooltip, 1));
        if (pendingMb > 0 || inFlightMb > 0)
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_PENDING,
                    WareworksLang.number(pendingMb).style(ChatFormatting.GOLD),
                    WareworksLang.number(inFlightMb).style(ChatFormatting.GOLD)).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        if (!stockFitted()) {
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_NO_STOCK).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        } else {
            Optional<FluidKey> stockFluid = stock.fluid().or(() -> filterFluid);
            if (stockFluid.isPresent())
                WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_STOCK, stockFluid.get().hoverName(),
                        WareworksLang.number(stock.millibuckets()).style(ChatFormatting.GOLD),
                        WareworksLang.number(STOCK_CAPACITY)).style(ChatFormatting.GRAY).forGoggles(tooltip, 1);
            else
                WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_STOCK_EMPTY,
                        WareworksLang.number(STOCK_CAPACITY)).style(ChatFormatting.GRAY).forGoggles(tooltip, 1);
        }
        reclaimFluid().ifPresent(old -> {
            if (filterFluid.isPresent())
                WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_RECLAIMING, old.hoverName(),
                        filterFluid.get().hoverName()).style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
            else
                WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_RECLAIMING_UNFILTERED, old.hoverName())
                        .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
        });
        fluidSummary.waiting().ifPresent(reason -> WareworksLang.translate(WareworksLang.GOGGLES_FLUID_STATION_WAITING,
                WareworksLang.translate(WareworksLang.noJobReasonKey(reason)).style(ChatFormatting.WHITE))
                .style(ChatFormatting.GOLD).forGoggles(tooltip, 1));
        addMakeLines(tooltip);
        return true;
    }

    /** "Being made: X mB" while orders for this output are open, else why its fluid cannot be made (issue #84). */
    private void addMakeLines(List<Component> tooltip) {
        if (fluidSummary.makingMb() > 0) {
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKING,
                    WareworksLang.number(fluidSummary.makingMb()).style(ChatFormatting.GOLD))
                    .style(ChatFormatting.GRAY).forGoggles(tooltip, 1);
            return;
        }
        Optional<RestockOutcome> refused = fluidSummary.makeRefused()
                .filter(WareworksLang.FLUID_MAKE_REASONS::contains);
        if (refused.isEmpty())
            return;
        WareworksLang.translate(WareworksLang.GOGGLES_FLUID_OUTPUT_MAKE_REFUSED,
                WareworksLang.translate(WareworksLang.fluidMakeReasonKey(refused.get())).style(ChatFormatting.WHITE))
                .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
        fluidSummary.makeAbout().ifPresent(about -> WareworksLang.translate(WareworksLang.KEEPER_MISSING_INGREDIENT,
                FluidContainers.missingName(refused.get() == RestockOutcome.WAITING_FOR_FLUID, about))
                .style(ChatFormatting.GOLD).forGoggles(tooltip, 1));
    }

    // --- persistence and sync -------------------------------------------------------------------------------------

    /** The hard bound a saved pending amount is clamped to at load: the configured open requests times a tank. */
    public static long pendingLoadBound() {
        return (long) WareworksConfig.maxOpenRequestsPerOutput() * FluidAmountSteps.MAX_MB;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        released.saveTo(tag, RELEASED_TANK_TAG, registries);
        stock.saveTo(tag, STOCK_TANK_TAG, registries);
        if (pendingMb > 0)
            tag.putInt(PENDING_TAG, pendingMb);
        if (clientPacket) {
            tag.putBoolean(STOCK_FITTED_TAG, stockFitted());
            tag.putLong(IN_FLIGHT_TAG, inFlightMb);
            CompoundTag summary = new CompoundTag();
            fluidSummary.write(summary, registries);
            tag.put(FLUID_SUMMARY_TAG, summary);
            return;
        }
        tag.putUUID(DEMAND_TAG, demandId);
        if (!fittedTank.isEmpty())
            tag.put(FITTED_TANK_TAG, fittedTank.save(registries));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            SingleFluidBuffer.loadInto(released, tag, RELEASED_TANK_TAG, registries);
            SingleFluidBuffer.loadInto(stock, tag, STOCK_TANK_TAG, registries);
            pendingMb = Math.max(0, tag.getInt(PENDING_TAG));
            // The client needs only whether one is fitted: a plain tank stands in for the real stack.
            fittedTank = tag.getBoolean(STOCK_FITTED_TAG) ? WareworksItems.CRANE_FLUID_TANK.asStack() : ItemStack.EMPTY;
            inFlightMb = Math.max(0L, tag.getLong(IN_FLIGHT_TAG));
            fluidSummary = FluidStationGoggleSummary.read(tag.getCompound(FLUID_SUMMARY_TAG), registries);
            return;
        }
        // A tag that is no full save is a schematic print landing on an output that is already standing (isFullSave):
        // it carries only the filter and the amount, and must not empty the tanks, drop pulses or end the live demand.
        if (isFullSave(tag))
            readFullSave(tag, registries);
        // Create's FilteringBehaviour#read sets the filter without its callback. On a standing output (a print or a
        // data merge with another filter, or a print without one) that is a filter change all the same; on a chunk
        // load or a fresh block entity the level is not set yet and the loaded filter is simply the applied one.
        if (level instanceof ServerLevel && !isRemoved())
            applyFilterFluid();
        else
            appliedFilterFluid = filterFluid();
    }

    private void readFullSave(CompoundTag tag, HolderLookup.Provider registries) {
        SingleFluidBuffer.loadInto(released, tag, RELEASED_TANK_TAG, registries);
        SingleFluidBuffer.loadInto(stock, tag, STOCK_TANK_TAG, registries);
        ItemStack loadedTank = tag.contains(FITTED_TANK_TAG)
                ? ItemStack.parseOptional(registries, tag.getCompound(FITTED_TANK_TAG)) : ItemStack.EMPTY;
        fittedTank = loadedTank.isEmpty() ? ItemStack.EMPTY
                : CraneFluidTankItem.setContent(loadedTank.copyWithCount(1), Optional.empty(), 0);
        if (fittedTank.isEmpty() && !stock.isEmpty()) {
            Wareworks.LOGGER.warn("A fluid output at {} had {} mB of {} saved in a stock tank that is not fitted; it is "
                    + "emptied", worldPosition, stock.millibuckets(), stock.fluid().orElse(null));
            stock.clear();
        }

        pendingMb = loadPending(tag.getInt(PENDING_TAG));
        notifiedFluid = released.fluid();
        if (tag.hasUUID(DEMAND_TAG)) {
            UUID loaded = tag.getUUID(DEMAND_TAG);
            UUID old = demandId;
            demandId = loaded;
            // A load onto a standing output (a data merge) replaces its demand: the warehouse hears about it. With pulses
            // still pending, the orders made for them follow the loaded id (issue #84, ADR-098 D8); without, they run on
            // and their fluid lands as stock.
            if (!loaded.equals(old) && level instanceof ServerLevel && !isRemoved())
                WarehouseRegistry.findController(level, worldPosition).ifPresent(controller -> {
                    if (pendingMb > 0)
                        controller.rebindFluidDemandAt(old, loaded, worldPosition);
                    else
                        controller.setFluidDemandAt(old, loaded, worldPosition);
                });
        }
    }

    /**
     * A saved pending amount, clamped only to {@code 0..}{@link #pendingLoadBound()}: a lower amount per pulse or a
     * lower cap never drops a pulse that was counted. A clamp writes one warning naming the output and both values.
     */
    private int loadPending(int saved) {
        long bound = pendingLoadBound();
        int clamped = (int) Math.max(0L, Math.min(bound, saved));
        if (clamped != saved)
            Wareworks.LOGGER.warn("A fluid output at {} had {} mB of pulses saved; clamped to {} mB", worldPosition,
                    saved, clamped);
        return clamped;
    }

    /** The {@code null} view: both tanks, read-only. */
    private final class BothTanksView implements IFluidHandler {
        @Override
        public int getTanks() {
            return 2;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return switch (tank) {
                case 0 -> released.contents();
                case 1 -> stock.contents();
                default -> FluidStack.EMPTY;
            };
        }

        @Override
        public int getTankCapacity(int tank) {
            return switch (tank) {
                case 0 -> RELEASED_CAPACITY;
                case 1 -> stockFitted() ? STOCK_CAPACITY : 0;
                default -> 0;
            };
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack resource) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return FluidStack.EMPTY;
        }
    }
}
