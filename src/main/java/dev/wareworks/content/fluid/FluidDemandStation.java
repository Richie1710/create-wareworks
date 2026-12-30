package dev.wareworks.content.fluid;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;

/**
 * A rack-wall block a tank crane delivers fluid to on its own demand (issue #77, ADR-094): the fluid output, and the
 * fluid filling station that shares its location kind ({@code LocationKind.FLUID_OUTPUT}). The controller and the
 * dispatch reach every such block through this interface instead of asking for one block class, so both share one
 * delivery path: the demand id as the request of a {@code TANK_DELIVER} trip, a line in the pour ledger owing
 * {@link #pendingMb()}, the pour room, and a reclaim trip while old fluid must go back into storage.
 * <p>
 * All amounts are millibuckets. Every answer is read from the block's current state; none of them may look up
 * capabilities or scan the world, because the controller asks on every ledger question.
 */
public interface FluidDemandStation extends CraneFluidPort {
    /** The block's world position. */
    BlockPos stationPos();

    /** The saved id the block orders under; a crane delivery carries it as its request id. */
    UUID demandId();

    /** The fluid the block asks for, empty while it asks for none. */
    Optional<FluidKey> demandFluid();

    /** What the block owes the player and has not received yet: the line its pour ledger entry owes. */
    int pendingMb();

    /**
     * What a lower-priority refill may bring while nothing is pending; it owes nothing in the pour ledger. A fluid
     * output's fitted stock tank; 0 for a block without one.
     */
    default int refillMb() {
        return 0;
    }

    /**
     * The smallest amount the block takes from one trip, and every trip must be a multiple of it: a filling station's
     * container need, since it fills whole containers only. 1 for a block that takes any amount.
     */
    default int portionMb() {
        return 1;
    }

    /** What a pour of the demand fluid may bring now. */
    int pourRoomMb();

    /** Whether old fluid must go back into storage before anything else moves. */
    boolean needsReclaim();

    /** The fluid a reclaim trip takes back, empty when nothing must go back. */
    Optional<FluidKey> reclaimFluid();

    /**
     * Whether a pulse the stock cannot serve may start production of the demand fluid (issue #84, ADR-098): the fluid
     * output's per-output option, off by default. The fluid filling station keeps this default and never starts
     * production.
     */
    default boolean makesFluid() {
        return false;
    }

    /** What the block holds of {@code fluid}, for a reclaim trip; 0 for a block that never holds fluid. */
    default int heldMb(FluidKey fluid) {
        return 0;
    }
}
