package dev.wareworks.core.production;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A {@link FluidSupply} that offers nothing of a called-for fluid (issue #83, ADR-027): a fluid a Stock Keeper row is
 * short of is held back for that row, so a restock of another row neither decides nor plans with it. Its delivery keeps
 * container, empty and content, only {@code fluidMb} reads 0, so a plan that would spend it refuses about that fluid;
 * buffer slots, stack sizes, the naming bucket, the bays' room and the fluid's own pause are the base's.
 *
 * @param <K> item key type
 */
public final class CalledForFluidSupply<K> implements FluidSupply<K> {
    private final FluidSupply<K> base;
    private final Set<String> calledFor;

    private CalledForFluidSupply(FluidSupply<K> base, Set<String> calledFor) {
        this.base = base;
        this.calledFor = calledFor;
    }

    /** {@code base} with every fluid of {@code calledFor} (registry ids) held back; {@code base} itself when none is. */
    public static <K> FluidSupply<K> of(FluidSupply<K> base, Set<String> calledFor) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(calledFor, "calledFor");
        if (calledFor.isEmpty())
            return base;
        return new CalledForFluidSupply<>(base, Set.copyOf(calledFor));
    }

    /** The supply whose called-for fluid this one holds back. */
    public FluidSupply<K> base() {
        return base;
    }

    @Override
    public Optional<Delivery<K>> delivery(String fluid) {
        Optional<Delivery<K>> delivery = base.delivery(fluid);
        if (!calledFor.contains(fluid))
            return delivery;
        return delivery.map(d -> new Delivery<>(d.container(), d.empty(), d.containerMb(), 0L));
    }

    @Override
    public int bufferSlots() {
        return base.bufferSlots();
    }

    @Override
    public int stackSize(K key) {
        return base.stackSize(key);
    }

    @Override
    public Optional<K> bucketOf(String fluid) {
        return base.bucketOf(fluid);
    }

    @Override
    public long roomMb(String fluid) {
        return base.roomMb(fluid);
    }

    @Override
    public boolean paused(String fluid) {
        return base.paused(fluid);
    }
}
