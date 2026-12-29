package dev.wareworks.content.fluid;

import java.util.Objects;
import java.util.Optional;

import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.job.TransportJob;

/**
 * What a crane job that carries fluid in a Crane Fluid Tank moves (issue #70, ADR-093): a pour, a collect out of a Fluid
 * Intake, a delivery to or a reclaim out of a Fluid Output. Such a job names its fluid by the fluid's filled bucket, and
 * its amounts are millibuckets. The crane's tank and the controller's crediting of a made fluid (issue #82, ADR-096) ask
 * the same question here, so they cannot disagree about which fluid a job moves.
 */
public final class TankJobs {
    private TankJobs() {
    }

    /** The fluid {@code job} carries: the one its key, the fluid's filled bucket, holds; empty for any other key. */
    public static Optional<FluidKey> fluidOf(TransportJob<ItemKey, RackPosition> job) {
        Objects.requireNonNull(job, "job");
        return FluidContainers.contents(job.key()).map(FluidContainers.Contents::fluid);
    }
}
