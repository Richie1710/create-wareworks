package dev.wareworks.content.fluid;

import java.util.UUID;

/**
 * A block a crane with a Crane Fluid Tank pumps fluid out of or pours fluid into (issue #77, ADR-094): a fluid bay, a
 * production station's tank compartments (issue #70, ADR-093), and the fluid intake and fluid output of issue #77.
 * <p>
 * The crane's pump and pour go through this one interface instead of asking for each block class in turn, so a new
 * station gets the crane's fluid trips by implementing it and nothing else.
 *
 * <h2>The contract</h2>
 * <ul>
 * <li><b>Only the crane calls it</b> ({@code CraneExecution}). It is the crane's own, ungated access: a player's pipe
 * reaches the block through {@code Capabilities.FluidHandler.BLOCK}, whose views may refuse what this allows (a fluid
 * bay with pipe extraction turned off still gives the crane its fluid).</li>
 * <li><b>Simulate first.</b> The crane asks with {@code simulate == true} and only then performs, in the same tick; a
 * real call must move exactly what the simulation answered, or less, never more.</li>
 * <li><b>It never mixes fluids.</b> {@link #craneDrain} hands out exactly the fluid asked for and answers 0 while the
 * block holds another one; {@link #cranePour} accepts nothing of a fluid the block cannot hold beside what it has.</li>
 * </ul>
 * Amounts are millibuckets. Nothing here moves an item.
 */
public interface CraneFluidPort {
    /**
     * The crane pumps up to {@code maxMb} of exactly {@code fluid} out of this block.
     *
     * @return the millibuckets drained (or that would be drained, when {@code simulate}); 0 for another fluid, for a
     *         block that never gives fluid back, and for {@code maxMb < 1}
     */
    int craneDrain(FluidKey fluid, int maxMb, boolean simulate);

    /**
     * The crane pours up to {@code mb} of {@code fluid} into this block. A partial pour is allowed.
     *
     * @return the millibuckets accepted (or that would be accepted, when {@code simulate})
     */
    int cranePour(FluidKey fluid, int mb, boolean simulate);

    /** Whether this block wants {@code fluid} at all right now; every port but a filtered fluid output wants all. */
    default boolean wantsFluid(FluidKey fluid) {
        return true;
    }

    /**
     * Whether a delivery serving {@code requestId} with {@code fluid} is still wanted here, so a crane carrying it should
     * pour or wait rather than reroute into a bay. A fluid output answers it from its live demand (issue #77); every
     * other port takes every delivery.
     */
    default boolean acceptsDelivery(UUID requestId, FluidKey fluid) {
        return true;
    }

    /**
     * {@link #acceptsDelivery(UUID, FluidKey)} for a crane that holds {@code heldMb} of {@code fluid} for the delivery:
     * a port that can only take whole portions (a filling station) refuses a remainder too small for its next one, so
     * the crane reroutes it into a bay instead of waiting. {@code heldMb} is the job's held amount, 0 before the pick
     * (a crane on its way to the bay is asked too), so 0 must be answered from the demand alone. The crane asks this one;
     * every port but such a station answers the two-argument question.
     */
    default boolean acceptsDelivery(UUID requestId, FluidKey fluid, int heldMb) {
        return acceptsDelivery(requestId, fluid);
    }
}
