package dev.wareworks.content.crane;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.DataResult;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.core.job.TankTrip;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * The tank of a stacker crane with a Crane Fluid Tank fitted (issue #70, ADR-093): {@value #CAPACITY_MB} mB of one
 * fluid. It forgets the fluid when it is empty.
 * <p>
 * Only the crane moves fluid in and out ({@link #add}, {@link #remove}): its pump at a Fluid Bay and its pour at a
 * production station. {@link #readOnlyView} is what the dock answers for a {@code null} capability query, so a fluid
 * census sees the fluid; it fills nothing and drains nothing, and a pipe asks with a real side and gets no handler at
 * all.
 * <p>
 * Saved by the dock under its own key ({@link #saveTo}), beside the upgrade slot and never in the handling head's tag.
 * Loading is bounded like a station tank's: the amount is clamped to {@code 0..}{@value #CAPACITY_MB} and a fluid this
 * game does not know loads as an empty tank with one warning naming its id.
 */
public final class CraneTank {
    /** What the tank holds, in millibuckets. */
    public static final int CAPACITY_MB = TankTrip.CRANE_TANK_MB;

    private static final String FLUID_TAG = "Fluid";
    private static final String AMOUNT_TAG = "Amount";

    private FluidStack stack = FluidStack.EMPTY;
    private final IFluidHandler readOnlyView = new ReadOnlyView();

    /** The fluid held, or empty for an empty tank. */
    public Optional<FluidKey> fluid() {
        return FluidKey.fromStack(stack);
    }

    /** What the tank holds, in millibuckets. */
    public int millibuckets() {
        return stack.getAmount();
    }

    public boolean isEmpty() {
        return stack.isEmpty();
    }

    /** The room left for {@code fluid}: the free room, or 0 while the tank holds another fluid. */
    public int room(FluidKey fluid) {
        if (stack.isEmpty())
            return CAPACITY_MB;
        return fluid.matches(stack) ? CAPACITY_MB - stack.getAmount() : 0;
    }

    /**
     * Adds up to {@code millibuckets} of {@code fluid}, as far as {@link #room} allows.
     *
     * @return the millibuckets added
     */
    public int add(FluidKey fluid, int millibuckets) {
        int added = Math.min(Math.max(0, millibuckets), room(fluid));
        if (added > 0)
            stack = fluid.toStack(stack.getAmount() + added);
        return added;
    }

    /**
     * Takes up to {@code millibuckets} out; the tank forgets its fluid once it is empty.
     *
     * @return the millibuckets taken
     */
    public int remove(int millibuckets) {
        int removed = Math.min(Math.max(0, millibuckets), stack.getAmount());
        if (removed > 0) {
            int left = stack.getAmount() - removed;
            stack = left <= 0 ? FluidStack.EMPTY : stack.copyWithAmount(left);
        }
        return removed;
    }

    /**
     * Replaces the contents: {@code millibuckets} of {@code fluid}, clamped to {@code 0..}{@value #CAPACITY_MB}; no
     * fluid or no amount is an empty tank. For the dock only (fitting a tank item, loading, a client packet).
     */
    public void set(Optional<FluidKey> fluid, int millibuckets) {
        int amount = Math.max(0, Math.min(CAPACITY_MB, millibuckets));
        stack = fluid.isEmpty() || amount == 0 ? FluidStack.EMPTY : fluid.get().toStack(amount);
    }

    /** Empties the tank without a word. */
    public void clear() {
        stack = FluidStack.EMPTY;
    }

    /** One tank of {@value #CAPACITY_MB} mB that tells what it holds and never fills nor drains. Stable instance. */
    public IFluidHandler readOnlyView() {
        return readOnlyView;
    }

    // --- persistence ----------------------------------------------------------------------------------------------

    /** Writes the contents under {@code name}; an empty tank writes nothing. Never throws. */
    public void saveTo(CompoundTag parent, String name, HolderLookup.Provider registries) {
        Optional<FluidKey> fluid = fluid();
        if (fluid.isEmpty())
            return;
        CompoundTag tag = new CompoundTag();
        fluid.get().saveTo(tag, FLUID_TAG, registries);
        tag.putInt(AMOUNT_TAG, stack.getAmount());
        parent.put(name, tag);
    }

    /**
     * Reads what {@link #saveTo} wrote under {@code name}; a missing key is an empty tank. The amount is clamped to
     * {@code 0..}{@value #CAPACITY_MB}, and a fluid this game does not know loads as an empty tank with one warning
     * naming its id. Never throws.
     */
    public static CraneTank loadFrom(CompoundTag parent, String name, HolderLookup.Provider registries) {
        CraneTank tank = new CraneTank();
        if (!parent.contains(name, Tag.TAG_COMPOUND))
            return tank;
        CompoundTag tag = parent.getCompound(name);
        int amount = Math.max(0, Math.min(CAPACITY_MB, tag.getInt(AMOUNT_TAG)));
        if (amount > 0)
            tank.set(decode(tag.get(FLUID_TAG), registries), amount);
        return tank;
    }

    /** The fluid, decoded without {@link FluidKey#load}'s own warning, so a loss is told exactly once. */
    private static Optional<FluidKey> decode(@Nullable Tag tag, HolderLookup.Provider registries) {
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
        // The id alone tells an unknown fluid (a removed mod) from a known one whose component patch did not read.
        String id = tag instanceof CompoundTag compound ? compound.getString("id") : "";
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location != null && BuiltInRegistries.FLUID.containsKey(location))
            Wareworks.LOGGER.warn("Could not read the crane tank fluid {}; the tank is emptied", tag);
        else
            Wareworks.LOGGER.warn("A stacker crane's tank held the unknown fluid {}; it is emptied",
                    id.isEmpty() ? tag : id);
        return Optional.empty();
    }

    /** The {@code null} query's view: one tank, read only. */
    private final class ReadOnlyView implements IFluidHandler {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank == 0 ? stack : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return tank == 0 ? CAPACITY_MB : 0;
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
