package dev.wareworks.content.fluid;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.PatternFluids;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;

/**
 * Which fluids a production pattern may name as its <b>result</b> (issue #82, ADR-096). A made fluid reaches the
 * warehouse only through a Fluid Intake, and the intake takes only a fluid that travels through its own bucket exactly
 * ({@link FluidContainers#roundTripsThroughBucket}, ADR-094 D9): a crane job names a fluid by its filled bucket. So a
 * fluid without a bucket (Create's tea, a potion) cannot be a result: the order could never be completed. The screen
 * click, the edit payload and the recipe viewer's lay all ask here.
 * <p>
 * Server and client alike; it reads the fluid registry and the bucket's fluid handler only.
 */
public final class FluidResults {
    private FluidResults() {
    }

    /**
     * The id a pattern stores for {@code fluid} as its result (its source form), or empty when the fluid cannot come back
     * through a Fluid Intake ({@link #canReturnThroughIntake}).
     */
    public static Optional<String> resultId(@Nullable Fluid fluid) {
        if (fluid == null)
            return Optional.empty();
        String id = PatternFluids.idOf(fluid);
        return canReturnThroughIntake(id) ? Optional.of(id) : Optional.empty();
    }

    /**
     * Whether the fluid {@code id} names may be a pattern's result: this installation has it (its source form), it has a
     * bucket item, and that bucket holds exactly this fluid with no data components, so a Fluid Intake takes it in and a
     * crane can carry it by its bucket's key.
     */
    public static boolean canReturnThroughIntake(@Nullable String id) {
        Optional<Fluid> fluid = PatternFluids.resolve(id);
        if (fluid.isEmpty())
            return false;
        if (fluid.get().getBucket() == Items.AIR)
            return false;
        return FluidContainers.roundTripsThroughBucket(FluidKey.of(fluid.get()));
    }

    /** The filled bucket of the fluid {@code id} names, or empty when it has none (issue #82). */
    public static Optional<ItemKey> bucketOf(@Nullable String id) {
        return PatternFluids.resolve(id).map(Fluid::getBucket).filter(bucket -> bucket != Items.AIR)
                .map(ItemKey::of);
    }
}
