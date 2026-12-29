package dev.wareworks.content.station;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.fluids.transfer.GenericItemFilling;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseRegistry;
import dev.wareworks.content.fluid.CraneFluidPort;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidDemandStation;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemHandlerSnapshots;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.item.ItemTypeSummaries;
import dev.wareworks.content.station.FluidFillingScreenState.Status;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.port.FillingQueue;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.util.WareworksLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.neoforged.neoforge.fluids.capability.wrappers.FluidBucketWrapper;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Block entity of the fluid filling station (ADR-095): the player's own empty containers are filled here with the
 * selected fluid, which a crane with a Crane Fluid Tank brings from the warehouse's fluid bays.
 * <p>
 * <b>No tank.</b> The station holds no fluid at all. A crane's pour ({@link #cranePour}) fills as many <b>whole</b>
 * containers of the input slot as the poured amount covers, in one call, with Create's {@code GenericItemFilling}, and
 * moves them into the output slot; whatever does not fill a whole container stays in the crane. So nothing is ever
 * left over, a break loses no fluid, and a fluid census sees the fluid only in the crane, the bays and the filled
 * containers. A glass bottle of water is no fluid container to a census ({@code FluidContainers}): its 250 mB leave
 * the fluid count when it is filled.
 * <p>
 * <b>Tank items</b> (ADR-095 D5 amendment): a container that needs more than one crane tank of the selected fluid and
 * takes any partial amount (a jetpack, a portable tank; its item fluid handler is no bucket wrapper and takes exactly
 * one tank when offered one) is filled over several trips. Each pour puts what the crane brings, up to one tank, into
 * that one item, which stays in the input slot with its new contents; once at most one tank of room is left it is an
 * ordinary whole container again, and the last pour fills it and moves it into the output. The input then holds at
 * most one tank item ({@link #inputLimit}). Every partial fill is checked: the selected fluid must have grown by
 * exactly the poured amount in one of the item's tanks, or nothing is poured.
 * <p>
 * <b>The demand.</b> What the station owes ({@link #pendingMb()}) is the pure {@link FillingQueue} over the input
 * stack, the selected fluid and the output slot's room: the whole needs of as many containers as one crane tank fills.
 * It is cached and recomputed on every slot change and selection change, never inside a ledger question. The station
 * orders under a saved {@link #demandId()}, which a crane delivery carries as its request; a new selection renews it
 * ({@link #renewDemand()}), so a crane carrying the old fluid pours it back into a bay. A crane that holds less than
 * the next container needs is refused ({@link #acceptsDelivery(UUID, FluidKey, int)}) and reroutes its rest.
 * <p>
 * <b>Slots.</b> Two: slot {@value #INPUT} takes empty containers of one kind that the selected fluid can fill (or, with
 * no fluid selected, any container with room), slot {@value #OUTPUT} holds the filled ones. The output holds up to
 * {@value #OUTPUT_LIMIT} filled containers even when they do not stack (a water bucket), so one trip of a crane tank
 * fills a stack of buckets; automation and players take them out one stack size at a time. Automation sees
 * {@link #automationView}: insert into the input only, extract from the output only, on every face but the aisle and
 * for a {@code null} query. The base class's buffer stays empty; {@link #bufferedItems()} lists both slots, so every
 * census counts them.
 * <p>
 * <b>Persistence.</b> Full saves carry the slots, the selection and the demand id; a schematic carries only the
 * selection ({@link #writeSafe}), and a print onto a standing station leaves its slots alone and changes only the
 * selection (a different fluid renews the demand id). The last fill ({@link FillRecord}) travels only in the client
 * packet, for the stream the renderer draws.
 */
public class FluidFillingStationBlockEntity extends WarehouseStationBlockEntity implements FluidDemandStation {
    /** The input slot: empty containers. */
    public static final int INPUT = 0;
    /** The output slot: filled containers. */
    public static final int OUTPUT = 1;
    /** Filled containers the output slot holds, whatever their own stack size. */
    public static final int OUTPUT_LIMIT = 64;
    /** NBT key of the two slots (full saves only). */
    public static final String SLOTS_TAG = "Slots";
    /** NBT key of the selected fluid (full saves, schematics and the client packet). */
    public static final String SELECTED_TAG = "Selected";
    /** NBT key of the station's demand id (full saves only). */
    public static final String DEMAND_TAG = "DemandId";
    /** NBT key of the last fill (client packet only). */
    public static final String LAST_FILL_TAG = "LastFill";
    /** NBT key of the queue and the status line in client packets (goggles). */
    public static final String FILL_SUMMARY_TAG = "FillSummary";
    /** NBT key of the input slot's next container, one of it (client packet only), for the renderer. */
    public static final String SHOWN_INPUT_TAG = "ShownInput";
    private static final String INPUT_TAG = "Input";
    /** The most a tank item is asked to take when its remaining room is measured. */
    private static final int ROOM_PROBE_MB = 1_000_000;
    private static final String OUTPUT_TAG = "Output";

    private final Slots slots = new Slots();
    private final IItemHandler automationView = new AutomationView();
    private Optional<FluidKey> selected = Optional.empty();
    private UUID demandId = UUID.randomUUID();
    /** The input stack as the selected fluid fills it, recomputed by {@link #recomputeQueue()}. */
    private FillingQueue queue = new FillingQueue(-1, 0, 0);
    /** One filled container of the input slot's kind, or empty while it cannot be filled. */
    private ItemStack filledSample = ItemStack.EMPTY;
    /** True while the station itself moves items between its slots, so a slot change does not recompute midway. */
    private boolean moving;
    private FillRecord lastFill = FillRecord.NONE;
    /** Server: the status as of the last goggle look; client: as synced. */
    private Status shownStatus = Status.WAITING;
    /** Server: what crane trips carried here as of the last goggle look; client: as synced. */
    private long inFlightMb;
    /**
     * One of the input slot's containers, as the renderer stands it on the grate between fills: kept in step with the
     * slot on the server (a change of kind is synced) and read from the client packet on the client.
     */
    private ItemStack shownInput = ItemStack.EMPTY;
    /**
     * Client only, never saved or synced: what {@code client.render.FluidFillingStationRenderer} last drew on the grate
     * ({@code null} if nothing since {@link #forgetDrawn()}), whether a stream ran with it, when ({@code Util#getNanos})
     * and how many frames drew a stream, so the visual harness can check that the stream was really drawn. A reference,
     * a flag and two longs, written per drawn frame without allocating.
     */
    @Nullable
    private ItemStack lastDrawnItem;
    private boolean lastDrawnStream;
    private long lastDrawnNanos = Long.MIN_VALUE;
    private long streamFramesDrawn;

    /**
     * One real pour as the client draws it: {@code count} containers filled from {@code startGameTime} on.
     *
     * @param startGameTime the game time of the pour
     * @param count         containers filled by it
     * @param emptyItem     one empty container as it went in
     * @param filledItem    one filled container as it came out
     * @param fluid         the fluid poured
     */
    public record FillRecord(long startGameTime, int count, ItemStack emptyItem, ItemStack filledItem,
                             Optional<FluidKey> fluid) {
        /** No fill yet. */
        public static final FillRecord NONE = new FillRecord(0L, 0, ItemStack.EMPTY, ItemStack.EMPTY,
                Optional.empty());

        CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Start", startGameTime);
            tag.putInt("Count", count);
            if (!emptyItem.isEmpty())
                tag.put("Empty", emptyItem.save(registries));
            if (!filledItem.isEmpty())
                tag.put("Filled", filledItem.save(registries));
            fluid.ifPresent(key -> key.saveTo(tag, "Fluid", registries));
            return tag;
        }

        static FillRecord load(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.isEmpty())
                return NONE;
            return new FillRecord(tag.getLong("Start"), Math.max(0, tag.getInt("Count")),
                    ItemStack.parseOptional(registries, tag.getCompound("Empty")),
                    ItemStack.parseOptional(registries, tag.getCompound("Filled")),
                    FluidKey.loadFrom(tag, "Fluid", registries));
        }
    }

    public FluidFillingStationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state, StationBuffer.MIN_SLOTS);
    }

    /** Registers the item view (listed in {@code WareworksCapabilities}); no fluid capability, the station holds none. */
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, WareworksBlockEntityTypes.FLUID_FILLING_STATION.get(),
                (be, side) -> be.itemView(side));
    }

    /** The view automation at {@code side} sees: none at the aisle, else insert into the input, extract the output. */
    @Nullable
    private IItemHandler itemView(@Nullable Direction side) {
        return side != null && side == facing() ? null : automationView;
    }

    /** Rotated (wrench, structure placement): the aisle face moved, so a cached view may be the wrong one. */
    @SuppressWarnings("deprecation")
    @Override
    public void setBlockState(BlockState state) {
        Direction before = facing();
        super.setBlockState(state);
        if (facing() != before && level != null)
            invalidateCapabilities();
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    /** Shares the fluid output's kind (ADR-095): the controller reaches both through {@link FluidDemandStation}. */
    @Override
    public LocationKind locationKind() {
        return LocationKind.FLUID_OUTPUT;
    }

    @Override
    public IItemHandler externalHandler() {
        return automationView;
    }

    // --- state ----------------------------------------------------------------------------------------------------

    /** Both slots, unrestricted beyond what a slot takes at all: for the station's own screen and for tests. */
    public IItemHandlerModifiable slots() {
        return slots;
    }

    /** The fluid the station fills with; empty while none is selected. */
    public Optional<FluidKey> selectedFluid() {
        return selected;
    }

    /** The input stack as the selected fluid fills it (cached). */
    public FillingQueue queue() {
        return queue;
    }

    /** The last real pour, for the renderer; {@link FillRecord#NONE} before the first. */
    public FillRecord lastFill() {
        return lastFill;
    }

    /** One of the input slot's containers (synced to the client), or an empty stack; for the renderer. */
    public ItemStack shownInput() {
        return shownInput;
    }

    /**
     * A client pose for the Ponder scene, whose level runs no crane pour and sends no packet: shows one of
     * {@code input} on the grate between fills and {@code fill} as the last pour. Does nothing on a server.
     */
    public void showClientFill(ItemStack input, FillRecord fill) {
        if (level == null || !level.isClientSide)
            return;
        shownInput = input.isEmpty() ? ItemStack.EMPTY : input.copyWithCount(1);
        lastFill = Objects.requireNonNull(fill, "fill");
    }

    /**
     * Records that the renderer just drew {@code drawn} on the grate (an empty stack for nothing), with a stream when
     * {@code streaming}, at {@code nanos}; client render thread only. See {@link #lastDrawnItem}.
     */
    public void recordDrawn(ItemStack drawn, boolean streaming, long nanos) {
        lastDrawnItem = drawn;
        lastDrawnStream = streaming;
        lastDrawnNanos = nanos;
        if (streaming)
            streamFramesDrawn++;
    }

    /** The stack last drawn on the grate, or {@code null} if nothing was drawn since {@link #forgetDrawn()}. */
    @Nullable
    public ItemStack lastDrawnItem() {
        return lastDrawnItem;
    }

    /** Whether the last drawn frame drew a stream. */
    public boolean lastDrawnStream() {
        return lastDrawnStream;
    }

    /** When the last frame was drawn ({@code Util#getNanos}), {@link Long#MIN_VALUE} if never. */
    public long lastDrawnNanos() {
        return lastDrawnNanos;
    }

    /** Frames that drew a stream since {@link #forgetDrawn()}. */
    public long streamFramesDrawn() {
        return streamFramesDrawn;
    }

    /** Forgets what was drawn, so a later check sees only what is drawn from now on. */
    public void forgetDrawn() {
        lastDrawnItem = null;
        lastDrawnStream = false;
        lastDrawnNanos = Long.MIN_VALUE;
        streamFramesDrawn = 0L;
    }

    /** Both slots, for every census. */
    @Override
    public InventorySnapshot<ItemKey> bufferedItems() {
        return ItemHandlerSnapshots.capture(slots);
    }

    /**
     * Server: selects {@code fluid} (empty clears the selection). Only a fluid a crane can carry (one that travels
     * through its bucket) is accepted. A different selection renews the demand, so a crane carrying the old fluid pours
     * it back into a bay; selecting the same fluid again changes nothing.
     *
     * @return whether the selection is now {@code fluid}
     */
    public boolean select(Optional<FluidKey> fluid) {
        if (fluid.isPresent() && !FluidOutputFilterBehaviour.acceptsFluid(fluid.get()))
            return false;
        if (fluid.equals(selected))
            return true;
        selected = fluid;
        renewDemand();
        recomputeQueue();
        stateChanged();
        return true;
    }

    /**
     * Whether {@code stack} may go into the input slot: with a fluid selected, a container that needs more than 0 and
     * at most one crane tank of it and comes out filled with it, or a tank item of it (filled over several trips);
     * with none selected, any container with room that does not need more than one crane tank of water or is a tank
     * item of water (a container that takes no water is not measured), so a container no trip could ever fill does not
     * block the insert-only input slot.
     */
    public boolean acceptsContainer(ItemStack stack) {
        if (stack.isEmpty())
            return false;
        ItemStack one = stack.copyWithCount(1);
        if (selected.isEmpty()) {
            FluidKey water = FluidKey.of(Fluids.WATER);
            return GenericItemFilling.canItemBeFilled(level, one)
                    && (needOf(one, water) <= FillingQueue.MAX_NEED_MB || tankRoomOf(one, water) > 0);
        }
        FluidKey fluid = selected.get();
        int need = needOf(one, fluid);
        if (need > FillingQueue.MAX_NEED_MB) {
            int room = tankRoomOf(one, fluid);
            return room > 0 && !filledOf(one, fluid, room).isEmpty()
                    && !partialFill(one, fluid, Math.min(FillingQueue.MAX_NEED_MB, room)).isEmpty();
        }
        return need > 0 && !filledOf(one, fluid, need).isEmpty();
    }

    /**
     * How many of {@code stack} the input slot holds: one of a tank item (for the selected fluid, or water with none
     * selected, or any item with more than one crane tank of room in a tank), else the item's own stack size. A
     * partially filled tank item differs in its components from its siblings, so a stack of them could never be filled
     * one by one.
     */
    public int inputLimit(ItemStack stack) {
        if (stack.isEmpty())
            return stack.getMaxStackSize();
        ItemStack one = stack.copyWithCount(1);
        boolean tank = tankRoomOf(one, selected.orElseGet(() -> FluidKey.of(Fluids.WATER))) > 0
                || hasRoomOverOneTank(one);
        return tank ? 1 : stack.getMaxStackSize();
    }

    /**
     * The remaining room of {@code one} for {@code fluid} if it is a <b>tank item</b> of it: no glass bottle or vanilla
     * bucket, an item fluid handler that is no bucket wrapper (and valid by Create's rule), more than one crane tank of
     * room, and exactly one tank taken when one tank is offered (so it takes partial amounts). Else -1.
     */
    private static int tankRoomOf(ItemStack one, FluidKey fluid) {
        if (one.is(Items.GLASS_BOTTLE) || one.is(Items.BUCKET))
            return -1;
        try {
            IFluidHandlerItem handler = tankHandlerOf(one);
            if (handler == null)
                return -1;
            int room = handler.fill(fluid.toStack(ROOM_PROBE_MB), FluidAction.SIMULATE);
            if (room <= FillingQueue.MAX_NEED_MB)
                return -1;
            IFluidHandlerItem fresh = tankHandlerOf(one);
            if (fresh == null
                    || fresh.fill(fluid.toStack(FillingQueue.MAX_NEED_MB), FluidAction.SIMULATE)
                            != FillingQueue.MAX_NEED_MB)
                return -1;
            return room;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Whether one of {@code one}'s tanks has more than one crane tank of room, whatever the fluid. */
    private static boolean hasRoomOverOneTank(ItemStack one) {
        try {
            IFluidHandlerItem handler = tankHandlerOf(one);
            if (handler == null)
                return false;
            for (int tank = 0; tank < handler.getTanks(); tank++)
                if ((long) handler.getTankCapacity(tank) - handler.getFluidInTank(tank).getAmount()
                        > FillingQueue.MAX_NEED_MB)
                    return true;
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The item fluid handler of a fresh copy of one {@code one}, or null when it is none, a bucket wrapper or invalid. */
    @Nullable
    private static IFluidHandlerItem tankHandlerOf(ItemStack one) {
        if (one.is(Items.GLASS_BOTTLE) || one.is(Items.BUCKET))
            return null;
        ItemStack probe = one.copyWithCount(1);
        IFluidHandlerItem handler = probe.getCapability(Capabilities.FluidHandler.ITEM);
        if (handler == null || handler instanceof FluidBucketWrapper
                || !GenericItemFilling.isFluidHandlerValid(probe, handler))
            return null;
        return handler;
    }

    /** Millibuckets of {@code fluid} in all tanks of {@code handler}. */
    private static long amountIn(IFluidHandlerItem handler, FluidKey fluid) {
        long total = 0L;
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            FluidStack inTank = handler.getFluidInTank(tank);
            if (!inTank.isEmpty() && FluidKey.of(inTank).equals(fluid))
                total += inTank.getAmount();
        }
        return total;
    }

    /**
     * Whether {@code after} holds exactly {@code mb} more of {@code fluid} than {@code before}, summed over the tanks of
     * its item fluid handler; false for an item without one.
     */
    private static boolean grewBy(ItemStack before, ItemStack after, FluidKey fluid, int mb) {
        try {
            IFluidHandlerItem was = before.copyWithCount(1).getCapability(Capabilities.FluidHandler.ITEM);
            IFluidHandlerItem now = after.copyWithCount(1).getCapability(Capabilities.FluidHandler.ITEM);
            if (was == null || now == null)
                return false;
            return amountIn(now, fluid) - amountIn(was, fluid) == mb;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * One tank item {@code one} with {@code mb} more of {@code fluid}, through its own handler's fill (which picks the
     * matching tank of an item with several), or empty unless exactly {@code mb} went in and the fluid grew by it.
     */
    private static ItemStack partialFill(ItemStack one, FluidKey fluid, int mb) {
        try {
            IFluidHandlerItem handler = tankHandlerOf(one);
            if (handler == null || handler.fill(fluid.toStack(mb), FluidAction.EXECUTE) != mb)
                return ItemStack.EMPTY;
            ItemStack result = handler.getContainer().copy();
            if (result.getCount() != 1 || !grewBy(one, result, fluid, mb))
                return ItemStack.EMPTY;
            return result;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Millibuckets one container of {@code one} takes of {@code fluid}, or -1. Probed with one tank and a millibucket
     * more, so a container that takes more than a tank answers more than {@link FillingQueue#MAX_NEED_MB}.
     */
    private int needOf(ItemStack one, FluidKey fluid) {
        return GenericItemFilling.getRequiredAmountForItem(level, one.copy(),
                fluid.toStack(FillingQueue.MAX_NEED_MB + 1));
    }

    /**
     * One container of {@code one} filled with {@code need} of {@code fluid}, or empty when the fill would not give a
     * container of that fluid (Create's fill trusts the amount and never checks it). A container whose item fluid
     * handler shows the fluid grown by exactly {@code need} in some tank passes (an item with a second fluid in another
     * tank, such as a jetpack with a lava and a water tank); else the filled container's contents must be the fluid.
     */
    private ItemStack filledOf(ItemStack one, FluidKey fluid, int need) {
        ItemStack probe = one.copyWithCount(1);
        ItemStack filled = GenericItemFilling.fillItem(level, need, probe, fluid.toStack(need));
        if (filled.isEmpty() || ItemStack.isSameItemSameComponents(filled, one))
            return ItemStack.EMPTY;
        if (grewBy(one, filled, fluid, need))
            return filled;
        Optional<FluidContainers.Contents> contents = FluidContainers.contentsOf(filled);
        if (contents.isPresent() && !contents.get().fluid().equals(fluid))
            return ItemStack.EMPTY;
        return filled;
    }

    /** Recomputes {@link #queue} and {@link #filledSample} from the slots and the selection. */
    private void recomputeQueue() {
        ItemStack input = slots.getStackInSlot(INPUT);
        filledSample = ItemStack.EMPTY;
        if (input.isEmpty() || selected.isEmpty()) {
            queue = new FillingQueue(-1, input.getCount(), 0);
            return;
        }
        ItemStack one = input.copyWithCount(1);
        int need = needOf(one, selected.get());
        if (need > FillingQueue.MAX_NEED_MB) {
            recomputeTankQueue(input, one, selected.get());
            return;
        }
        if (need < 1) {
            queue = new FillingQueue(-1, input.getCount(), 0);
            return;
        }
        ItemStack filled = filledOf(one, selected.get(), need);
        if (filled.isEmpty()) {
            queue = new FillingQueue(-1, input.getCount(), 0);
            return;
        }
        filledSample = filled;
        queue = new FillingQueue(need, input.getCount(), outputRoomFor(filled));
    }

    /**
     * The queue of a container needing more than one crane tank: a tank item (exactly one of it in the input) owes up
     * to one tank of its remaining room while the output has room for it filled; anything else cannot be filled.
     * {@link #filledSample} is the item filled to full, which is what the output will have to take at the end.
     */
    private void recomputeTankQueue(ItemStack input, ItemStack one, FluidKey fluid) {
        int room = tankRoomOf(one, fluid);
        ItemStack full = room > 0 && input.getCount() == 1 ? filledOf(one, fluid, room) : ItemStack.EMPTY;
        // The first pour is a partial fill, not a full one: a handler that passes the full fill but not the exact
        // partial step (rounding, converting) would let a crane wait here forever with nothing ever poured.
        if (full.isEmpty() || partialFill(one, fluid, Math.min(FillingQueue.MAX_NEED_MB, room)).isEmpty()) {
            queue = new FillingQueue(-1, input.getCount(), 0);
            return;
        }
        filledSample = full;
        queue = FillingQueue.tankItem(room, input.getCount(), outputRoomFor(full));
    }

    /** How many of {@code filled} the output slot can still take. */
    private int outputRoomFor(ItemStack filled) {
        ItemStack output = slots.getStackInSlot(OUTPUT);
        if (output.isEmpty())
            return OUTPUT_LIMIT;
        return ItemStack.isSameItemSameComponents(output, filled) ? Math.max(0, OUTPUT_LIMIT - output.getCount()) : 0;
    }

    // --- FluidDemandStation ---------------------------------------------------------------------------------------

    @Override
    public BlockPos stationPos() {
        return worldPosition;
    }

    @Override
    public UUID demandId() {
        return demandId;
    }

    /** The selected fluid: what the station asks the cranes for. */
    @Override
    public Optional<FluidKey> demandFluid() {
        return selected;
    }

    /** The whole needs of the containers one crane tank fills ({@link FillingQueue#demandMb()}). */
    @Override
    public int pendingMb() {
        return queue.demandMb();
    }

    /**
     * One container's need: the station fills whole containers only, so a trip smaller than this, or not a multiple of
     * it, would be refused at the station. 1 for a tank item (any amount serves) and while nothing is fillable (and
     * nothing is owed).
     */
    @Override
    public int portionMb() {
        return queue.portionMb();
    }

    /** A pour may bring exactly what the station owes. */
    @Override
    public int pourRoomMb() {
        return queue.demandMb();
    }

    /** The station never holds fluid, so nothing ever goes back. */
    @Override
    public boolean needsReclaim() {
        return false;
    }

    @Override
    public Optional<FluidKey> reclaimFluid() {
        return Optional.empty();
    }

    // --- the crane ------------------------------------------------------------------------------------------------

    /** {@link CraneFluidPort}: the station holds no fluid and gives none back. */
    @Override
    public int craneDrain(FluidKey fluid, int maxMb, boolean simulate) {
        return 0;
    }

    /**
     * {@link CraneFluidPort}: only the selected fluid; fills as many whole containers as {@code mb} covers (at most one
     * tank's worth and the output's room), moves them into the output slot and answers their total need. A remainder
     * smaller than the next container stays in the crane.
     */
    @Override
    public int cranePour(FluidKey fluid, int mb, boolean simulate) {
        if (mb < 1 || selected.filter(fluid::equals).isEmpty())
            return 0;
        if (queue.tankItem())
            return pourIntoTankItem(fluid, mb, simulate);
        int count = queue.fillable(mb);
        if (count < 1 || filledSample.isEmpty())
            return 0;
        int need = queue.needMb();
        if (simulate)
            return count * need;
        ItemStack empty = slots.getStackInSlot(INPUT).copyWithCount(1);
        ItemStack lastFilled = ItemStack.EMPTY;
        int filled = 0;
        moving = true;
        try {
            for (int i = 0; i < count; i++) {
                if (slots.getStackInSlot(INPUT).isEmpty())
                    break;
                ItemStack result = filledOf(empty, fluid, need);
                if (result.isEmpty() || !slots.insertItem(OUTPUT, result, true).isEmpty())
                    break;
                slots.extractItem(INPUT, 1, false);
                slots.insertItem(OUTPUT, result.copy(), false);
                lastFilled = result;
                filled++;
            }
        } finally {
            moving = false;
        }
        if (filled > 0 && level != null)
            lastFill = new FillRecord(level.getGameTime(), filled, empty, lastFilled.copyWithCount(1),
                    Optional.of(fluid));
        recomputeQueue();
        refreshShownInput();
        stateChanged();
        return filled * need;
    }

    /**
     * A pour into the tank item in the input slot: up to one tank of its remaining room goes into that one item, which
     * stays in the input with its new contents; the crane keeps the rest. Nothing is poured unless the fill is exact.
     */
    private int pourIntoTankItem(FluidKey fluid, int mb, boolean simulate) {
        int amount = queue.pourMb(mb);
        ItemStack input = slots.getStackInSlot(INPUT);
        if (amount < 1 || input.getCount() != 1)
            return 0;
        ItemStack before = input.copy();
        ItemStack after = partialFill(before, fluid, amount);
        if (after.isEmpty())
            return 0;
        if (simulate)
            return amount;
        moving = true;
        try {
            slots.setStackInSlot(INPUT, after);
        } finally {
            moving = false;
        }
        if (level != null)
            lastFill = new FillRecord(level.getGameTime(), 1, before, after.copy(), Optional.of(fluid));
        recomputeQueue();
        refreshShownInput();
        stateChanged();
        return amount;
    }

    /** {@link CraneFluidPort}: the station wants exactly its selected fluid. */
    @Override
    public boolean wantsFluid(FluidKey fluid) {
        return selected.filter(fluid::equals).isPresent();
    }

    /** {@link CraneFluidPort}: wanted while it serves the current demand with the selected fluid and something is owed. */
    @Override
    public boolean acceptsDelivery(UUID requestId, FluidKey fluid) {
        return demandId.equals(requestId) && wantsFluid(fluid) && queue.demandMb() > 0;
    }

    /**
     * {@link CraneFluidPort}: a crane holding {@code heldMb} is wanted only while that fills at least the first queued
     * container (any amount the tank item really takes for a tank item); a smaller remainder is refused, so the crane pours it back into a bay
     * instead of waiting here.
     */
    @Override
    public boolean acceptsDelivery(UUID requestId, FluidKey fluid, int heldMb) {
        if (heldMb <= 0)
            return acceptsDelivery(requestId, fluid);
        if (!demandId.equals(requestId) || !wantsFluid(fluid) || !queue.fits(heldMb))
            return false;
        // A tank item is checked against its real partial fill, so a crane whose load it would refuse is sent back to
        // a bay instead of waiting here.
        return !queue.tankItem() || cranePour(fluid, heldMb, true) > 0;
    }

    // --- changes --------------------------------------------------------------------------------------------------

    private void onSlotsChanged() {
        setChanged();
        if (moving)
            return;
        FillingQueue before = queue;
        recomputeQueue();
        boolean inputChanged = refreshShownInput();
        if (queue.demandMb() != before.demandMb())
            stateChanged();
        else if ((inputChanged || !queue.equals(before)) && level != null && !level.isClientSide)
            sendData(); // the goggles show the containers waiting, the grate the next container
    }

    /**
     * Keeps {@link #shownInput} in step with the input slot: one of its containers, or empty.
     *
     * @return whether the kind shown changed (a count change of the same kind is no change)
     */
    private boolean refreshShownInput() {
        ItemStack input = slots.getStackInSlot(INPUT);
        if (input.isEmpty() ? shownInput.isEmpty() : ItemStack.isSameItemSameComponents(input, shownInput))
            return false;
        shownInput = input.isEmpty() ? ItemStack.EMPTY : input.copyWithCount(1);
        return true;
    }

    /** A stack of a slot changed in place (a menu merge grows the stack it holds): the queue follows it. */
    void slotsTouched() {
        onSlotsChanged();
    }

    /** Saved, synced and told to the warehouse. */
    private void stateChanged() {
        setChanged();
        if (level == null)
            return;
        sendData();
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.contentChanged(level, worldPosition);
    }

    /**
     * Server: the station now orders under a fresh id. The controller forgets the old one and cancels every crane job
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

    private Optional<WarehouseControllerBlockEntity> controller() {
        if (level == null || level.isClientSide || isRemoved())
            return Optional.empty();
        return WarehouseRegistry.findController(level, worldPosition);
    }

    /**
     * The controller of the warehouse this station is a <b>member</b> of (server): {@link WarehouseRegistry#findController}
     * alone also answers for a station at a rack position that faces away from the aisle.
     */
    public Optional<WarehouseControllerBlockEntity> memberController() {
        return controller().filter(controller -> controller.locationAt(worldPosition)
                .map(record -> record.kind() == LocationKind.FLUID_OUTPUT).orElse(false));
    }

    // --- screen ---------------------------------------------------------------------------------------------------

    /**
     * Opens the station's screen for {@code player} (server). The extra data carries the block position, so the client
     * finds the block entity behind it.
     *
     * @return whether a screen was opened
     */
    public boolean openScreen(ServerPlayer player) {
        Objects.requireNonNull(player, "player");
        if (level == null || level.isClientSide || isRemoved())
            return false;
        MenuProvider provider = new SimpleMenuProvider(
                (id, inventory, owner) -> FluidFillingMenu.create(id, inventory, this),
                getBlockState().getBlock().getName());
        return player.openMenu(provider, extra -> extra.writeBlockPos(worldPosition)).isPresent();
    }

    /** Whether {@code player} may use this station, by vanilla's container rule; asked every tick by the menu. */
    @Override
    public boolean canPlayerUse(Player player) {
        Objects.requireNonNull(player, "player");
        return !isRemoved() && Container.stillValidBlockEntity(this, player);
    }

    /**
     * Server: what the status line of the screen and the goggles says now, the most pressing first: no warehouse, no
     * fluid, no container, containers the fluid cannot fill, a full output, then the warehouse's own reason why the
     * fluid waits ({@code WarehouseControllerBlockEntity#outputWaitReason}), else a trip on its way or a crane to come.
     */
    public Status status() {
        Optional<WarehouseControllerBlockEntity> controller = memberController();
        if (controller.isEmpty())
            return Status.NO_WAREHOUSE;
        return status(controller.get());
    }

    private Status status(WarehouseControllerBlockEntity controller) {
        if (selected.isEmpty())
            return Status.NO_FLUID;
        if (slots.getStackInSlot(INPUT).isEmpty())
            return Status.NO_CONTAINER;
        if (!queue.fillableContainer())
            return Status.UNFILLABLE;
        if (queue.outputRoom() < 1)
            return Status.OUTPUT_FULL;
        Optional<NoJobReason> reason = controller.outputWaitReasonAt(worldPosition);
        if (reason.isPresent()) {
            switch (reason.get()) {
                case NO_TANK_CRANE:
                    return Status.NO_TANK_CRANE;
                case NOT_IN_STOCK:
                    return Status.NOT_IN_STOCK;
                case OUTPUT_FULL:
                    return Status.OUTPUT_FULL;
                default:
                    break;
            }
        }
        return controller.pourLedger().inFlight(demandId) > 0 ? Status.ON_ITS_WAY : Status.WAITING;
    }

    /**
     * Server: what the screen shows now: one row per fluid in the warehouse's stock that a crane can carry, with what
     * the bays hold of it and what this station may still take, and the status line. One walk over the fluid stock's
     * totals; asked by an open screen's push only, never per tick.
     */
    public FluidFillingScreenState screenState() {
        Optional<WarehouseControllerBlockEntity> found = memberController();
        if (found.isEmpty())
            return new FluidFillingScreenState(List.of(), Status.NO_WAREHOUSE, 0L);
        WarehouseControllerBlockEntity controller = found.get();
        List<FluidKey> fluids = new ArrayList<>();
        Map<FluidKey, Long> totals = controller.fluidStockIndex().totals();
        for (Map.Entry<FluidKey, Long> entry : totals.entrySet()) {
            if (entry.getValue() > 0 && FluidOutputFilterBehaviour.acceptsFluid(entry.getKey()))
                fluids.add(entry.getKey());
        }
        fluids.sort(FluidKey.ORDER);
        if (fluids.size() > FluidFillingScreenState.MAX_ROWS)
            fluids = fluids.subList(0, FluidFillingScreenState.MAX_ROWS);
        Map<FluidKey, Long> available = controller.fluidAvailableToLine(fluids, demandId);
        List<FluidFillingScreenState.Row> rows = new ArrayList<>(fluids.size());
        for (FluidKey fluid : fluids)
            rows.add(new FluidFillingScreenState.Row(fluid, totals.getOrDefault(fluid, 0L),
                    available.getOrDefault(fluid, 0L)));
        return new FluidFillingScreenState(rows, status(controller), controller.pourLedger().inFlight(demandId));
    }

    // --- lifecycle ------------------------------------------------------------------------------------------------

    /** Registers the saved demand id with the warehouse, so a delivery for it counts as live after a reload. */
    @Override
    public void onLoad() {
        super.onLoad();
        // The client knows the queue only from the packet; its slots are never filled.
        if (level != null && !level.isClientSide) {
            recomputeQueue();
            refreshShownInput();
        }
        if (level instanceof ServerLevel)
            controller().ifPresent(c -> c.setFluidDemandAt(null, demandId, worldPosition));
    }

    /** Real removal (not a chunk unload): the demand is over, and a crane carrying for it pours back into a bay. */
    @Override
    public void remove() {
        super.remove();
        if (level instanceof ServerLevel)
            WarehouseRegistry.findController(level, worldPosition)
                    .ifPresent(controller -> controller.clearFluidDemand(demandId));
    }

    /** Block broken or replaced (server): both slots drop; there is no fluid to lose. */
    @Override
    public void destroy() {
        super.destroy();
        if (level == null || level.isClientSide)
            return;
        moving = true;
        try {
            for (int slot = 0; slot < slots.getSlots(); slot++) {
                ItemStack stack = slots.getStackInSlot(slot);
                if (stack.isEmpty())
                    continue;
                slots.setStackInSlot(slot, ItemStack.EMPTY);
                // An output stack larger than the item's own stack size drops as several item stacks.
                int max = Math.max(1, stack.getMaxStackSize());
                for (int left = stack.getCount(); left > 0; left -= max)
                    Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                            stack.copyWithCount(Math.min(max, left)));
            }
        } finally {
            moving = false;
        }
    }

    /** Commands and structure placement empty both slots without a drop. */
    @Override
    public void clearContent() {
        super.clearContent();
        moving = true;
        try {
            for (int slot = 0; slot < slots.getSlots(); slot++)
                slots.setStackInSlot(slot, ItemStack.EMPTY);
        } finally {
            moving = false;
        }
        recomputeQueue();
        refreshShownInput();
    }

    // --- goggles --------------------------------------------------------------------------------------------------

    @Override
    protected StationGoggleSummary createSummary() {
        return new StationGoggleSummary(WarehouseRegistry.assignmentOf(level, worldPosition, this),
                ItemTypeSummaries.of(bufferedItems(), GOGGLE_TOP_ENTRIES), 0, 0L, 0L, Optional.empty(), 0L, false,
                PortCollectSummary.NONE, PackageUnpackSummary.NONE);
    }

    @Override
    protected String goggleHeaderKey() {
        return WareworksLang.GOGGLES_FLUID_FILLING_STATION;
    }

    /** The status as of the last goggle look (server) or sync (client). */
    public Status shownStatus() {
        return shownStatus;
    }

    /** What crane trips carry here, as of the last goggle look (server) or sync (client). */
    public long inFlightMb() {
        return inFlightMb;
    }

    @Override
    public void onGoggleObserved() {
        if (level == null || level.isClientSide || isVirtual() || isRemoved())
            return;
        Status next = status();
        long carried = memberController().map(c -> c.pourLedger().inFlight(demandId)).orElse(0L);
        if (next != shownStatus || carried != inFlightMb) {
            shownStatus = next;
            inFlightMb = carried;
            markSummaryDirty();
        }
        super.onGoggleObserved();
    }

    /** The selected fluid, the containers waiting and their need, the next trip, what is on its way and the status. */
    @Override
    protected void addStationGoggleLines(List<Component> tooltip, StationGoggleSummary shown) {
        if (selected.isPresent())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_FILLING_FLUID,
                    selected.get().hoverName().copy().withStyle(ChatFormatting.WHITE)).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        else
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_FILLING_NO_FLUID).style(ChatFormatting.GOLD)
                    .forGoggles(tooltip, 1);
        if (queue.count() > 0 && queue.fillableContainer())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_FILLING_WAITING,
                    WareworksLang.number(queue.count()).style(ChatFormatting.GOLD),
                    WareworksLang.number(queue.needMb()).style(ChatFormatting.GOLD)).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        if (queue.demandMb() > 0)
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_FILLING_TRIP,
                    WareworksLang.number(queue.demandMb()).style(ChatFormatting.GOLD),
                    WareworksLang.number(inFlightMb).style(ChatFormatting.GOLD)).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        if (shownStatus.problem() || shownStatus == Status.NO_CONTAINER)
            WareworksLang.translate(WareworksLang.fluidFillingStatusKey(shownStatus),
                    selected.map(FluidKey::hoverName).orElse(Component.empty()),
                    WareworksLang.number(inFlightMb))
                    .style(shownStatus.problem() ? ChatFormatting.RED : ChatFormatting.GRAY).forGoggles(tooltip, 1);
    }

    // --- persistence and sync -------------------------------------------------------------------------------------

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        selected.ifPresent(fluid -> fluid.saveTo(tag, SELECTED_TAG, registries));
        if (clientPacket) {
            if (lastFill.count() > 0)
                tag.put(LAST_FILL_TAG, lastFill.save(registries));
            ItemStack input = slots.getStackInSlot(INPUT);
            if (!input.isEmpty())
                tag.put(SHOWN_INPUT_TAG, input.copyWithCount(1).save(registries));
            CompoundTag fill = new CompoundTag();
            fill.putInt("Need", queue.needMb());
            fill.putInt("Count", queue.count());
            fill.putInt("Room", queue.outputRoom());
            fill.putBoolean("Tank", queue.tankItem());
            fill.putString("Status", shownStatus.name());
            fill.putLong("InFlight", inFlightMb);
            tag.put(FILL_SUMMARY_TAG, fill);
            return;
        }
        CompoundTag slotsTag = new CompoundTag();
        ItemStack input = slots.getStackInSlot(INPUT);
        ItemStack output = slots.getStackInSlot(OUTPUT);
        if (!input.isEmpty())
            slotsTag.put(INPUT_TAG, input.save(registries));
        if (!output.isEmpty())
            slotsTag.put(OUTPUT_TAG, output.save(registries));
        tag.put(SLOTS_TAG, slotsTag);
        tag.putUUID(DEMAND_TAG, demandId);
    }

    /**
     * What a schematic carries along: the selected fluid and nothing else. A station without a selection writes
     * nothing, so an unconfigured one adds nothing to a schematic.
     */
    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        selected.ifPresent(fluid -> fluid.saveTo(tag, SELECTED_TAG, registries));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            selected = FluidKey.loadFrom(tag, SELECTED_TAG, registries);
            lastFill = FillRecord.load(tag.getCompound(LAST_FILL_TAG), registries);
            shownInput = ItemStack.parseOptional(registries, tag.getCompound(SHOWN_INPUT_TAG));
            CompoundTag fill = tag.getCompound(FILL_SUMMARY_TAG);
            queue = new FillingQueue(fill.getInt("Need"), Math.max(0, fill.getInt("Count")),
                    Math.max(0, fill.getInt("Room")), fill.getBoolean("Tank"));
            shownStatus = Status.byName(fill.getString("Status")).orElse(Status.WAITING);
            inFlightMb = Math.max(0L, fill.getLong("InFlight"));
            return;
        }
        if (isFullSave(tag)) {
            readFullSave(tag, registries);
            return;
        }
        // A schematic print onto a standing station: only its selection, and only when the print names one.
        Optional<FluidKey> printed = FluidKey.loadFrom(tag, SELECTED_TAG, registries);
        if (printed.isEmpty())
            return;
        if (level instanceof ServerLevel && !isRemoved())
            select(printed);
        else
            selected = printed;
    }

    private void readFullSave(CompoundTag tag, HolderLookup.Provider registries) {
        Optional<FluidKey> loadedSelection = FluidKey.loadFrom(tag, SELECTED_TAG, registries);
        selected = loadedSelection.filter(FluidOutputFilterBehaviour::acceptsFluid);
        CompoundTag slotsTag = tag.getCompound(SLOTS_TAG);
        moving = true;
        try {
            slots.setStackInSlot(INPUT, slotsTag.contains(INPUT_TAG, Tag.TAG_COMPOUND)
                    ? ItemStack.parseOptional(registries, slotsTag.getCompound(INPUT_TAG)) : ItemStack.EMPTY);
            slots.setStackInSlot(OUTPUT, slotsTag.contains(OUTPUT_TAG, Tag.TAG_COMPOUND)
                    ? ItemStack.parseOptional(registries, slotsTag.getCompound(OUTPUT_TAG)) : ItemStack.EMPTY);
        } finally {
            moving = false;
        }
        if (tag.hasUUID(DEMAND_TAG)) {
            UUID loaded = tag.getUUID(DEMAND_TAG);
            UUID old = demandId;
            demandId = loaded;
            // A load onto a standing station (a data merge) replaces its demand: the warehouse hears about it.
            if (!loaded.equals(old) && level instanceof ServerLevel && !isRemoved())
                WarehouseRegistry.findController(level, worldPosition)
                        .ifPresent(controller -> controller.setFluidDemandAt(old, loaded, worldPosition));
        }
        recomputeQueue();
        refreshShownInput();
        if (level instanceof ServerLevel && !isRemoved())
            stateChanged();
    }

    // --- item handlers --------------------------------------------------------------------------------------------

    /**
     * The two slots: the input takes only fillable containers (one tank item at most, {@link #inputLimit}), the output
     * holds up to {@value #OUTPUT_LIMIT}.
     */
    private final class Slots extends ItemStackHandler
            implements FluidFillingMenu.Touchable, FluidFillingMenu.InputLimit {
        Slots() {
            super(2);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == OUTPUT || acceptsContainer(stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return OUTPUT_LIMIT;
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return slot == OUTPUT ? OUTPUT_LIMIT : Math.min(super.getStackLimit(slot, stack), inputLimit(stack));
        }

        @Override
        public int inputLimit(ItemStack stack) {
            return FluidFillingStationBlockEntity.this.inputLimit(stack);
        }

        @Override
        protected void onContentsChanged(int slot) {
            onSlotsChanged();
        }

        @Override
        public void touched() {
            slotsTouched();
        }
    }

    /** What automation sees: insert into the input only, extract from the output only. */
    private final class AutomationView implements IItemHandler {
        @Override
        public int getSlots() {
            return slots.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slots.getStackInSlot(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot == INPUT ? slots.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot == OUTPUT ? slots.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return slots.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT && slots.isItemValid(slot, stack);
        }
    }
}
