package dev.wareworks.content.station;

import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.WarehouseRegistry;
import dev.wareworks.content.fluid.CraneFluidPort;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.FluidTypeSummaries;
import dev.wareworks.content.fluid.SingleFluidBuffer;
import dev.wareworks.core.job.IntakeTrip;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.util.WareworksLang;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

/**
 * Block entity of the fluid intake (issue #77, ADR-094): the fluid counterpart of the warehouse input. A player's pipe
 * fills its {@value IntakeTrip#BUFFER_MB} mB buffer on any face but the aisle; a crane with a Crane Fluid Tank pumps it
 * empty into a Fluid Bay (Task 4).
 * <p>
 * <b>One fluid at a time, and only one that has a bucket.</b> The buffer ({@link SingleFluidBuffer}) is bound to its
 * fluid while it holds any, so a pipe of another fluid stalls until the crane has emptied it. A fluid that does not
 * travel through its own bucket exactly ({@link FluidContainers#roundTripsThroughBucket}: no bucket item, or data
 * components a plain bucket does not carry) is refused at the pipe, because a crane job names its fluid by the filled
 * bucket (ADR-093); the goggles name the last such fluid (not saved).
 * <p>
 * <b>Capabilities.</b> {@code FluidHandler.BLOCK} answers the buffer's fill-only view on every face but the aisle, its
 * read-only view for a {@code null} query (a fluid census sees the buffer, nothing drains it), and nothing at the aisle.
 * No item capability: the station's item buffer of the base class stays empty and unreachable.
 * <p>
 * <b>Crane.</b> {@link #craneDrain} drains the buffer; {@link #cranePour} takes nothing. The warehouse is told through
 * {@link WarehouseRegistry#contentChanged} only when the buffer turns from empty to filled or back, or changes fluid,
 * never on every millibucket a pipe pushes.
 * <p>
 * <b>Loss and copies.</b> Breaking the block loses the buffer with one log line naming fluid and millibuckets (a fluid
 * has no drop form). {@link #clearContent()} empties it, so a command or a structure placement never copies fluid. The
 * buffer is saved as {@value #INTAKE_TANK_TAG} in a full save only: a schematic print onto a standing intake keeps its
 * buffer, and {@code writeSafe} (schematics, clipboards) carries no fluid at all.
 */
public class FluidIntakeBlockEntity extends WarehouseStationBlockEntity implements CraneFluidPort {
    /** NBT key of the saved buffer (full saves and the client packet). */
    public static final String INTAKE_TANK_TAG = "IntakeTank";
    /** NBT key of the fluid goggle data in client packets. */
    public static final String FLUID_SUMMARY_TAG = "FluidGoggleSummary";
    /** What the buffer holds. */
    public static final int CAPACITY = IntakeTrip.BUFFER_MB;

    private final SingleFluidBuffer tank;
    /** The fluid the warehouse was last told about: empty and filled, or a change of fluid, notify; a millibucket not. */
    private Optional<FluidKey> notifiedFluid = Optional.empty();
    /** The last fluid refused at the pipe for its bucket (server, not saved), and the last one let in (a cache). */
    private @Nullable FluidKey lastRefused;
    private @Nullable FluidKey lastAccepted;
    private FluidStationGoggleSummary fluidSummary = FluidStationGoggleSummary.NONE;

    public FluidIntakeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state, StationBuffer.MIN_SLOTS);
        tank = new SingleFluidBuffer(CAPACITY, this::onTankChanged, this::acceptsAtPipe);
    }

    /** Registers the sided fluid views (listed in {@code WareworksCapabilities}); no item capability. */
    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, WareworksBlockEntityTypes.FLUID_INTAKE.get(),
                (be, side) -> be.fluidView(side));
    }

    /** The view a pipe at {@code side} sees: read-only for {@code null}, none at the aisle, fill-only elsewhere. */
    @Nullable
    private IFluidHandler fluidView(@Nullable Direction side) {
        if (side == null)
            return tank.readOnlyView();
        return side == facing() ? null : tank.fillOnlyView();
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

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    @Override
    public LocationKind locationKind() {
        return LocationKind.FLUID_INPUT;
    }

    /** No item capability; the base class's buffer stays empty. */
    @Override
    public IItemHandler externalHandler() {
        return EmptyItemHandler.INSTANCE;
    }

    // --- the buffer -----------------------------------------------------------------------------------------------

    public SingleFluidBuffer buffer() {
        return tank;
    }

    /** Whether the buffer holds any fluid. */
    public boolean hasFluid() {
        return !tank.isEmpty();
    }

    /**
     * The pipe gate, asked for a fluid that would bind the empty buffer: only one that travels through its own bucket
     * exactly. Remembers the last refusal for the goggles and caches the last answer, since a pipe asks every tick.
     */
    private boolean acceptsAtPipe(FluidKey fluid) {
        if (fluid.equals(lastAccepted))
            return true;
        if (fluid.equals(lastRefused))
            return false;
        if (FluidContainers.roundTripsThroughBucket(fluid)) {
            lastAccepted = fluid;
            return true;
        }
        lastRefused = fluid;
        markSummaryDirty();
        return false;
    }

    /** The buffer changed for real: saved, goggles resynced on the next look, the warehouse told on a state change. */
    private void onTankChanged() {
        setChanged();
        markSummaryDirty();
        Optional<FluidKey> now = tank.fluid();
        if (now.equals(notifiedFluid))
            return;
        notifiedFluid = now;
        if (now.isPresent())
            lastRefused = null; // a fluid got in: the refusal is over
        if (level instanceof ServerLevel && !isRemoved())
            WarehouseRegistry.contentChanged(level, worldPosition);
    }

    // --- the crane ------------------------------------------------------------------------------------------------

    /** {@link CraneFluidPort}: the crane pumps the buffer, exactly the fluid it asks for. */
    @Override
    public int craneDrain(FluidKey fluid, int maxMb, boolean simulate) {
        return tank.drain(fluid, maxMb, simulate);
    }

    /** {@link CraneFluidPort}: an intake takes fluid only from pipes, never from a crane. */
    @Override
    public int cranePour(FluidKey fluid, int mb, boolean simulate) {
        return 0;
    }

    // --- lifecycle ------------------------------------------------------------------------------------------------

    /** Block broken or replaced (server): the buffer is lost with one log line, since a fluid has no drop form. */
    @Override
    public void destroy() {
        super.destroy();
        if (level == null || level.isClientSide)
            return;
        tank.fluid().ifPresent(fluid ->
                // No section sign: Minecraft's log layout strips formatting codes.
                Wareworks.LOGGER.info("A fluid intake at {} was broken holding {} mB of {}; a fluid has no drop form, "
                        + "so it is lost", worldPosition, tank.millibuckets(), fluid));
        tank.clear();
    }

    /** Commands and structure placement empty the buffer too, without a word. */
    @Override
    public void clearContent() {
        super.clearContent();
        tank.clear();
        notifiedFluid = Optional.empty();
    }

    // --- goggles --------------------------------------------------------------------------------------------------

    public FluidStationGoggleSummary fluidSummary() {
        return fluidSummary;
    }

    @Override
    public void onGoggleObserved() {
        if (level == null || level.isClientSide || isVirtual() || isRemoved())
            return;
        FluidStationGoggleSummary next = new FluidStationGoggleSummary(
                lastRefused == null ? "" : FluidTypeSummaries.fluidId(lastRefused.getFluid()), waitReason(),
                awaitedByAnOrder());
        if (!next.equals(fluidSummary)) {
            fluidSummary = next;
            markSummaryDirty();
        }
        super.onGoggleObserved();
    }

    /**
     * Why the buffer waits for a crane, as the warehouse's last dispatch saw it (issue #77): no fluid bay takes it, a
     * stock keeper's maximum, or no crane with a tank. Empty while it holds nothing.
     */
    protected Optional<NoJobReason> waitReason() {
        if (level == null || tank.isEmpty())
            return Optional.empty();
        return WarehouseRegistry.findController(level, worldPosition)
                .flatMap(controller -> controller.intakeWaitReasonAt(worldPosition));
    }

    /**
     * Whether an open order of the warehouse makes the fluid this intake holds (issue #82, ADR-096): the crane collects
     * it before other work. False while it holds nothing.
     */
    private boolean awaitedByAnOrder() {
        Optional<FluidKey> held = tank.fluid();
        if (level == null || held.isEmpty())
            return false;
        String id = PatternFluids.idOf(held.get().getFluid());
        return WarehouseRegistry.findController(level, worldPosition)
                .map(controller -> controller.awaitedResultFluids().contains(id)).orElse(false);
    }

    @Override
    protected String goggleHeaderKey() {
        return WareworksLang.GOGGLES_FLUID_INTAKE;
    }

    /** Header, aisle assignment, the buffer, a refusal at the pipe and why it waits; no item buffer listing. */
    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        WareworksLang.translate(goggleHeaderKey()).forGoggles(tooltip);
        summary().assignment().addGoggleLines(tooltip, misalignedHintKey(), 1);
        Optional<FluidKey> held = tank.fluid();
        if (held.isPresent())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_BUFFER, held.get().hoverName(),
                    WareworksLang.number(tank.millibuckets()).style(ChatFormatting.GOLD), WareworksLang.number(CAPACITY))
                    .style(ChatFormatting.GRAY).forGoggles(tooltip, 1);
        else
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_BUFFER_EMPTY).style(ChatFormatting.GRAY)
                    .forGoggles(tooltip, 1);
        FluidStationGoggleSummary shown = fluidSummary;
        if (!shown.refusedFluid().isEmpty())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_INTAKE_NO_BUCKET, fluidName(shown.refusedFluid()))
                    .style(ChatFormatting.GOLD).forGoggles(tooltip, 1);
        if (shown.awaited())
            WareworksLang.translate(WareworksLang.GOGGLES_FLUID_INTAKE_AWAITED).style(ChatFormatting.AQUA)
                    .forGoggles(tooltip, 1);
        shown.waiting().ifPresent(reason -> WareworksLang.translate(WareworksLang.GOGGLES_FLUID_STATION_WAITING,
                WareworksLang.translate(WareworksLang.noJobReasonKey(reason)).style(ChatFormatting.WHITE))
                .style(ChatFormatting.GOLD).forGoggles(tooltip, 1));
        return true;
    }

    /** The display name of the fluid with {@code id}, or the id itself for a fluid this game does not know. */
    static Component fluidName(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        Fluid fluid = location == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(location);
        return fluid == Fluids.EMPTY ? Component.literal(id) : FluidKey.of(fluid).hoverName();
    }

    // --- persistence and sync -------------------------------------------------------------------------------------

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tank.saveTo(tag, INTAKE_TANK_TAG, registries);
        if (clientPacket) {
            CompoundTag summary = new CompoundTag();
            fluidSummary.write(summary, registries);
            tag.put(FLUID_SUMMARY_TAG, summary);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            SingleFluidBuffer.loadInto(tank, tag, INTAKE_TANK_TAG, registries);
            fluidSummary = FluidStationGoggleSummary.read(tag.getCompound(FLUID_SUMMARY_TAG), registries);
            return;
        }
        // A tag that is no full save is a schematic print landing on an intake that is already standing (isFullSave):
        // it carries no fluid and must not empty the buffer. A full save without the key is an empty buffer.
        if (isFullSave(tag)) {
            SingleFluidBuffer.loadInto(tank, tag, INTAKE_TANK_TAG, registries);
            if (level instanceof ServerLevel && !tank.fluid().equals(notifiedFluid)) {
                notifiedFluid = tank.fluid();
                WarehouseRegistry.contentChanged(level, worldPosition);
            } else {
                notifiedFluid = tank.fluid();
            }
        }
    }
}
