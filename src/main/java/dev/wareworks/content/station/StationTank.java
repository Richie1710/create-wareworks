package dev.wareworks.content.station;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.DataResult;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.core.job.TankTrip;
import dev.wareworks.core.production.StationTankFaces;
import dev.wareworks.core.production.StationTankFaces.Face;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * The tank of a production station (issue #70, ADR-093): two compartments of {@value #CAPACITY} mB, one fluid each. A
 * compartment is bound to its fluid while it is not empty and forgets it when it is pumped empty.
 * <p>
 * <b>Only the crane fills it</b> ({@link #pour}); everything outside drains it. The views handed to the capability
 * ({@link #view}) answer {@code fill} with 0 on every face and for a {@code null} query, so a pipe or a pump can pump
 * out but never in, and a crane never has to take anything back.
 * <p>
 * <b>Which face drains which compartment</b> is {@link StationTankFaces}' rule, reached only through
 * {@link StationTankSides#faceOf}. Create asks exactly this question with the real face: a pipe or pump decides whether
 * a neighbour is a fluid endpoint through {@code FluidPropagator.hasFluidCapability} /
 * {@code PumpBlockEntity#hasReachedValidEndpoint} with {@code Capabilities.FluidHandler.BLOCK} on the touching face,
 * and its {@code FlowSource.FluidHandler} keeps a {@code BlockCapabilityCache} for that same face and drains only
 * through the view it returns ({@code drain(1, SIMULATE)} to probe, then the real drain). So each face gets one stable
 * view instance whose compartment is decided on every call: a pump on the back keeps draining the first fluid when the
 * second one arrives, and never sees the second.
 * <p>
 * The {@code null} view holds both compartments, so a fluid census sees everything; it drains too, but never fills.
 * Changes made through any view are reported to {@code onDrained}, so the station can save and resync them.
 */
public final class StationTank {
    /** How many compartments a station tank has: a pattern has at most two fluid cells. */
    public static final int COMPARTMENTS = 2;
    /** What one compartment holds, in millibuckets. */
    public static final int CAPACITY = TankTrip.STATION_COMPARTMENT_MB;

    private static final String COMPARTMENTS_TAG = "Compartments";
    private static final String INDEX_TAG = "Index";
    private static final String FLUID_TAG = "Fluid";
    private static final String AMOUNT_TAG = "Amount";

    private final FluidStack[] stacks = { FluidStack.EMPTY, FluidStack.EMPTY };
    private final Runnable onDrained;
    private final IFluidHandler bothView = new BothView();
    private final Map<Face, IFluidHandler> faceViews = new EnumMap<>(Face.class);

    /** @param onDrained run after a view drained something for real (not on a simulation) */
    public StationTank(Runnable onDrained) {
        this.onDrained = onDrained;
        for (Face face : Face.values())
            if (face != Face.AISLE)
                faceViews.put(face, new FaceView(face));
    }

    // --- reading --------------------------------------------------------------------------------------------------

    /** A copy of compartment {@code index}'s contents. */
    public FluidStack compartment(int index) {
        return stacks[index].copy();
    }

    /** Whether no compartment holds anything. */
    public boolean isEmpty() {
        return stacks[0].isEmpty() && stacks[1].isEmpty();
    }

    /** The compartment holding {@code fluid}, or empty. */
    public OptionalInt compartmentOf(FluidKey fluid) {
        for (int i = 0; i < COMPARTMENTS; i++)
            if (fluid.matches(stacks[i]))
                return OptionalInt.of(i);
        return OptionalInt.empty();
    }

    /** What the tank holds of {@code fluid}, in millibuckets. */
    public long amountOf(FluidKey fluid) {
        OptionalInt index = compartmentOf(fluid);
        return index.isPresent() ? stacks[index.getAsInt()].getAmount() : 0L;
    }

    /**
     * The room a pour of {@code fluid} has: the free room of the compartment bound to it; else {@value #CAPACITY} when
     * an empty compartment is left over after every fluid in {@code otherInbound} that has no compartment of its own
     * claimed one; else −1 (no compartment can take this fluid).
     *
     * @param otherInbound fluids whose pours are planned or under way to this station; {@code fluid} itself is ignored
     */
    public long roomFor(FluidKey fluid, Set<FluidKey> otherInbound) {
        OptionalInt bound = compartmentOf(fluid);
        if (bound.isPresent())
            return CAPACITY - stacks[bound.getAsInt()].getAmount();
        int empty = 0;
        for (FluidStack stack : stacks)
            if (stack.isEmpty())
                empty++;
        for (FluidKey other : otherInbound)
            if (!other.equals(fluid) && compartmentOf(other).isEmpty())
                empty--;
        return empty > 0 ? CAPACITY : -1L;
    }

    /** {@link #roomFor(FluidKey, Set)} with nothing else inbound. */
    public long roomFor(FluidKey fluid) {
        return roomFor(fluid, Set.of());
    }

    // --- the crane's side -----------------------------------------------------------------------------------------

    /**
     * Pours up to {@code millibuckets} of {@code fluid} into the compartment bound to it, else into the first empty one.
     * A partial pour is allowed.
     *
     * @return the millibuckets taken (or that would be taken, when {@code simulate})
     */
    public int pour(FluidKey fluid, int millibuckets, boolean simulate) {
        if (millibuckets <= 0)
            return 0;
        OptionalInt target = compartmentOf(fluid);
        if (target.isEmpty()) {
            for (int i = 0; i < COMPARTMENTS && target.isEmpty(); i++)
                if (stacks[i].isEmpty())
                    target = OptionalInt.of(i);
        }
        if (target.isEmpty())
            return 0;
        int index = target.getAsInt();
        int held = stacks[index].getAmount();
        int taken = Math.min(millibuckets, CAPACITY - held);
        if (taken <= 0)
            return 0;
        if (!simulate)
            stacks[index] = fluid.toStack(held + taken);
        return taken;
    }

    /** Empties both compartments without a word: commands, structure placement and a break that logged already. */
    public void clear() {
        stacks[0] = FluidStack.EMPTY;
        stacks[1] = FluidStack.EMPTY;
    }

    // --- capability views -----------------------------------------------------------------------------------------

    /**
     * The drain-only view a pipe at {@code side} of a station whose aisle side is {@code aisle} sees: both compartments
     * for a {@code null} side, otherwise the stable view of the side's {@link Face}, and {@code null} at the aisle.
     */
    @Nullable
    public IFluidHandler view(@Nullable Direction side, Direction aisle) {
        if (side == null)
            return bothView;
        return StationTankSides.faceOf(side, aisle).map(faceViews::get).orElse(null);
    }

    private FluidStack drainFrom(int index, int maxAmount, IFluidHandler.FluidAction action) {
        FluidStack held = stacks[index];
        if (held.isEmpty() || maxAmount <= 0)
            return FluidStack.EMPTY;
        int drained = Math.min(maxAmount, held.getAmount());
        FluidStack result = held.copyWithAmount(drained);
        if (action.execute()) {
            int left = held.getAmount() - drained;
            stacks[index] = left <= 0 ? FluidStack.EMPTY : held.copyWithAmount(left);
            onDrained.run();
        }
        return result;
    }

    private OptionalInt compartmentAt(Face face) {
        return StationTankFaces.compartmentAt(face, !stacks[0].isEmpty(), !stacks[1].isEmpty());
    }

    /** One face of the station: one tank, the compartment the face drains at the moment it is asked. */
    private final class FaceView implements IFluidHandler {
        private final Face face;

        private FaceView(Face face) {
            this.face = face;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            OptionalInt index = compartmentAt(face);
            return tank == 0 && index.isPresent() ? stacks[index.getAsInt()].copy() : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return tank == 0 ? CAPACITY : 0;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            OptionalInt index = compartmentAt(face);
            if (index.isEmpty() || resource.isEmpty()
                    || !FluidStack.isSameFluidSameComponents(resource, stacks[index.getAsInt()]))
                return FluidStack.EMPTY;
            return drainFrom(index.getAsInt(), resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            OptionalInt index = compartmentAt(face);
            return index.isEmpty() ? FluidStack.EMPTY : drainFrom(index.getAsInt(), maxDrain, action);
        }
    }

    /** The {@code null} query: both compartments, drained in order, never filled. */
    private final class BothView implements IFluidHandler {
        @Override
        public int getTanks() {
            return COMPARTMENTS;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank >= 0 && tank < COMPARTMENTS ? stacks[tank].copy() : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return tank >= 0 && tank < COMPARTMENTS ? CAPACITY : 0;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.isEmpty())
                return FluidStack.EMPTY;
            for (int i = 0; i < COMPARTMENTS; i++)
                if (FluidStack.isSameFluidSameComponents(resource, stacks[i]))
                    return drainFrom(i, resource.getAmount(), action);
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            for (int i = 0; i < COMPARTMENTS; i++)
                if (!stacks[i].isEmpty())
                    return drainFrom(i, maxDrain, action);
            return FluidStack.EMPTY;
        }
    }

    // --- persistence ----------------------------------------------------------------------------------------------

    /** The non-empty compartments; an empty tank saves an empty list. Never throws. */
    public CompoundTag save(HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int i = 0; i < COMPARTMENTS; i++) {
            Optional<FluidKey> key = FluidKey.fromStack(stacks[i]);
            if (key.isEmpty())
                continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt(INDEX_TAG, i);
            key.get().saveTo(entry, FLUID_TAG, registries);
            entry.putInt(AMOUNT_TAG, stacks[i].getAmount());
            list.add(entry);
        }
        CompoundTag tag = new CompoundTag();
        tag.put(COMPARTMENTS_TAG, list);
        return tag;
    }

    /**
     * Replaces the contents with what {@link #save} wrote; a missing tag empties the tank. Bounded like
     * {@link StationBuffer}: an amount is clamped to {@code 0..}{@value #CAPACITY}, an index outside the two
     * compartments is skipped, and a fluid this game does not know (its mod removed) loads as an empty compartment with
     * one warning naming the id. Never throws.
     */
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        clear();
        ListTag list = tag.getList(COMPARTMENTS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int index = entry.getInt(INDEX_TAG);
            int amount = Math.max(0, Math.min(CAPACITY, entry.getInt(AMOUNT_TAG)));
            if (index < 0 || index >= COMPARTMENTS || amount == 0 || !stacks[index].isEmpty())
                continue;
            decode(entry.get(FLUID_TAG), registries, index)
                    .ifPresent(fluid -> stacks[index] = fluid.toStack(amount));
        }
    }

    /** The compartment's fluid, decoded without {@link FluidKey#load}'s own warning, so a loss is told exactly once. */
    private static Optional<FluidKey> decode(@Nullable Tag tag, HolderLookup.Provider registries, int index) {
        if (tag == null)
            return Optional.empty();
        try {
            DataResult<FluidKey> result =
                    FluidKey.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag);
            if (result.result().isPresent())
                return result.result();
        } catch (RuntimeException ignored) {
            // told below
        }
        String id = tag instanceof CompoundTag compound ? compound.getString("id") : tag.toString();
        Wareworks.LOGGER.warn("A production station's tank compartment {} held the unknown fluid {}; it is emptied",
                index + 1, id);
        return Optional.empty();
    }
}
