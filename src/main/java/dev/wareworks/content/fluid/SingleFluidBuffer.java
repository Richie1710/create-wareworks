package dev.wareworks.content.fluid;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.DataResult;

import dev.wareworks.Wareworks;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * One tank of one fluid at a time (issue #77, ADR-094): the fluid intake's buffer and, from Task 5 on, the fluid
 * output's released and stock tanks. It is bound to its fluid while it holds any and forgets it when it is empty, like
 * a compartment of {@code StationTank}.
 * <p>
 * <b>Three views, one stable instance each.</b> A Create pipe keeps a {@code BlockCapabilityCache} per face and talks
 * to whatever instance it got, so the views never change identity: {@link #fillOnlyView()} fills and never drains
 * (the intake's pipe side), {@link #drainOnlyView()} drains and never fills (the output's pipe side), and
 * {@link #readOnlyView()} does neither and only shows the contents (the {@code null} query a fluid census reads).
 * <p>
 * <b>The crane's own side</b> is {@link #fill(FluidKey, int, boolean)} and {@link #drain(FluidKey, int, boolean)}, in
 * millibuckets, never mixing two fluids. The optional gate ({@link #SingleFluidBuffer(int, Runnable, Predicate)}) is
 * asked only for a fluid that would bind an empty tank, so a fluid the block refuses never gets in by any path.
 * <p>
 * Every real change (not a simulation, and not {@link #clear()} or a load) runs {@code onChanged}, so the block can save
 * and resync. Persistence never throws: an amount is clamped to the capacity, and a fluid this game does not know loads
 * as an empty tank with one warning naming the id.
 */
public final class SingleFluidBuffer {
    private static final String FLUID_TAG = "Fluid";
    private static final String AMOUNT_TAG = "Amount";

    private final int capacity;
    private final Runnable onChanged;
    private final Predicate<FluidKey> accepts;
    private final IFluidHandler fillOnly = new View(true, false);
    private final IFluidHandler drainOnly = new View(false, true);
    private final IFluidHandler readOnly = new View(false, false);

    private FluidStack stack = FluidStack.EMPTY;

    /** A tank that takes every fluid. */
    public SingleFluidBuffer(int capacityMb, Runnable onChanged) {
        this(capacityMb, onChanged, fluid -> true);
    }

    /**
     * @param capacityMb what the tank holds, in millibuckets (at least 1)
     * @param onChanged  run after every real change
     * @param accepts    whether a fluid may bind the empty tank; asked on every fill of an empty tank, simulations too
     */
    public SingleFluidBuffer(int capacityMb, Runnable onChanged, Predicate<FluidKey> accepts) {
        if (capacityMb < 1)
            throw new IllegalArgumentException("capacity must be positive: " + capacityMb);
        this.capacity = capacityMb;
        this.onChanged = Objects.requireNonNull(onChanged, "onChanged");
        this.accepts = Objects.requireNonNull(accepts, "accepts");
    }

    // --- reading --------------------------------------------------------------------------------------------------

    /** The fluid the tank is bound to; empty while it holds nothing. */
    public Optional<FluidKey> fluid() {
        return FluidKey.fromStack(stack);
    }

    /** What the tank holds, in millibuckets. */
    public int millibuckets() {
        return stack.getAmount();
    }

    public int capacity() {
        return capacity;
    }

    public boolean isEmpty() {
        return stack.isEmpty();
    }

    /** A copy of the contents. */
    public FluidStack contents() {
        return stack.copy();
    }

    /**
     * The room for {@code fluid}: the free room while the tank holds that fluid or nothing, 0 while it holds another one.
     * The gate is not asked: this is the room, not a promise that the fluid is let in.
     */
    public int room(FluidKey fluid) {
        if (stack.isEmpty())
            return capacity;
        return fluid.matches(stack) ? capacity - stack.getAmount() : 0;
    }

    // --- moving fluid ---------------------------------------------------------------------------------------------

    /**
     * Fills up to {@code mb} of {@code fluid}; a partial fill is allowed. Nothing of a fluid the tank cannot hold beside
     * what it has, and nothing of a fluid the gate refuses while the tank is empty.
     *
     * @return the millibuckets taken (or that would be taken, when {@code simulate})
     */
    public int fill(FluidKey fluid, int mb, boolean simulate) {
        if (mb <= 0)
            return 0;
        if (stack.isEmpty() ? !accepts.test(fluid) : !fluid.matches(stack))
            return 0;
        int taken = Math.min(mb, capacity - stack.getAmount());
        if (taken <= 0)
            return 0;
        if (!simulate) {
            stack = fluid.toStack(stack.getAmount() + taken);
            onChanged.run();
        }
        return taken;
    }

    /**
     * Drains up to {@code mb} of exactly {@code fluid}; 0 while the tank holds another fluid or nothing.
     *
     * @return the millibuckets drained (or that would be drained, when {@code simulate})
     */
    public int drain(FluidKey fluid, int mb, boolean simulate) {
        if (mb <= 0 || !fluid.matches(stack))
            return 0;
        int drained = Math.min(mb, stack.getAmount());
        if (!simulate) {
            int left = stack.getAmount() - drained;
            stack = left <= 0 ? FluidStack.EMPTY : stack.copyWithAmount(left);
            onChanged.run();
        }
        return drained;
    }

    /**
     * Sets the contents outright (clamped to {@code 0..capacity}; a missing fluid or 0 empties the tank). For tests and
     * for the block's own moves; the gate is not asked. Runs {@code onChanged} when the contents really changed.
     */
    public void set(Optional<FluidKey> fluid, int mb) {
        FluidStack next = replacement(fluid, mb);
        if (FluidStack.matches(next, stack))
            return;
        stack = next;
        onChanged.run();
    }

    /** Empties the tank without a word: commands, structure placement and a break that logged already. */
    public void clear() {
        stack = FluidStack.EMPTY;
    }

    private FluidStack replacement(Optional<FluidKey> fluid, int mb) {
        int amount = Math.max(0, Math.min(capacity, mb));
        return fluid.isEmpty() || amount == 0 ? FluidStack.EMPTY : fluid.get().toStack(amount);
    }

    // --- capability views -----------------------------------------------------------------------------------------

    /** The view that only fills (a pipe pushing in); stable. */
    public IFluidHandler fillOnlyView() {
        return fillOnly;
    }

    /** The view that only drains (a pump pulling out); stable. */
    public IFluidHandler drainOnlyView() {
        return drainOnly;
    }

    /** The view that neither fills nor drains: the contents for a {@code null} query; stable. */
    public IFluidHandler readOnlyView() {
        return readOnly;
    }

    private final class View implements IFluidHandler {
        private final boolean fills;
        private final boolean drains;

        private View(boolean fills, boolean drains) {
            this.fills = fills;
            this.drains = drains;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank == 0 ? stack.copy() : FluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return tank == 0 ? capacity : 0;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack resource) {
            if (!fills || tank != 0 || resource.isEmpty())
                return false;
            FluidKey key = FluidKey.of(resource);
            return stack.isEmpty() ? accepts.test(key) : key.matches(stack);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (!fills || resource.isEmpty())
                return 0;
            return SingleFluidBuffer.this.fill(FluidKey.of(resource), resource.getAmount(), action.simulate());
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (!drains || resource.isEmpty() || !FluidStack.isSameFluidSameComponents(resource, stack))
                return FluidStack.EMPTY;
            return drainUpTo(resource.getAmount(), action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (!drains || stack.isEmpty())
                return FluidStack.EMPTY;
            return drainUpTo(maxDrain, action);
        }

        private FluidStack drainUpTo(int maxDrain, FluidAction action) {
            FluidKey held = FluidKey.of(stack);
            int drained = SingleFluidBuffer.this.drain(held, maxDrain, action.simulate());
            return held.toStack(drained);
        }
    }

    // --- persistence ----------------------------------------------------------------------------------------------

    /** Writes the contents under {@code name}, only while the tank is not empty. Never throws. */
    public void saveTo(CompoundTag parent, String name, HolderLookup.Provider registries) {
        Optional<FluidKey> key = fluid();
        if (key.isEmpty())
            return;
        CompoundTag tag = new CompoundTag();
        key.get().saveTo(tag, FLUID_TAG, registries);
        if (!tag.contains(FLUID_TAG))
            return; // the key could not be encoded (FluidKey#save warned): nothing a load could read back
        tag.putInt(AMOUNT_TAG, stack.getAmount());
        parent.put(name, tag);
    }

    /**
     * Replaces the contents of {@code buffer} with what {@link #saveTo} wrote under {@code name}; a missing tag empties
     * it. An amount is clamped to {@code 0..capacity}, and a fluid this game does not know (its mod removed) loads as an
     * empty tank with one warning naming the id. Runs no {@code onChanged}. Never throws.
     */
    public static void loadInto(SingleFluidBuffer buffer, CompoundTag parent, String name,
            HolderLookup.Provider registries) {
        buffer.clear();
        if (!parent.contains(name, Tag.TAG_COMPOUND))
            return;
        CompoundTag tag = parent.getCompound(name);
        int amount = Math.max(0, Math.min(buffer.capacity, tag.getInt(AMOUNT_TAG)));
        if (amount == 0)
            return;
        decode(tag.get(FLUID_TAG), registries, name).ifPresent(fluid -> buffer.stack = fluid.toStack(amount));
    }

    /** The fluid, decoded without {@link FluidKey#load}'s own warning, so a loss is told exactly once. */
    private static Optional<FluidKey> decode(@Nullable Tag tag, HolderLookup.Provider registries, String name) {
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
        Wareworks.LOGGER.warn("A fluid tank ({}) held the unknown fluid {}; it is emptied", name, id);
        return Optional.empty();
    }
}
