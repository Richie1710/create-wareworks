package dev.wareworks.content.controller;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.LocationKind;

/**
 * What the cranes are already bringing to the fluid bays, in millibuckets (issue #72): pours on their way <b>into a
 * bay</b> (a tank return trip, or a pour rerouted back) and filled containers being stored there. A crane that looks for a
 * bay for its tank's fluid counts this against the bay's room, so two cranes never choose the same room. Never saved:
 * rebuilt per question from the cranes' jobs, which include the ones given out earlier in the same dispatch.
 * <p>
 * Pure Java over generic keys, so it is unit tested without a world.
 *
 * @param <F> fluid key type
 * @param <L> location type
 */
public final class InboundFluid<F, L> {
    /** The fluid in one filled container of a key, and how much of it. */
    public record Contents<F>(F fluid, int millibuckets) {
        public Contents {
            Objects.requireNonNull(fluid, "fluid");
        }
    }

    private final Map<L, Map<F, Long>> inbound = new HashMap<>();

    private InboundFluid() {
    }

    /**
     * @param jobs     the jobs of the cranes that are on their way
     * @param contents what one item of a key holds, empty for a key that is no filled container
     */
    public static <K, F, L> InboundFluid<F, L> of(Collection<? extends TransportJob<K, L>> jobs,
            Function<K, Optional<Contents<F>>> contents) {
        Objects.requireNonNull(jobs, "jobs");
        Objects.requireNonNull(contents, "contents");
        InboundFluid<F, L> result = new InboundFluid<>();
        for (TransportJob<K, L> job : jobs) {
            if (job == null || job.targetKind() != LocationKind.STORAGE)
                continue;
            long amount = job.picked() ? job.heldAmount() : job.plannedAmount();
            if (amount <= 0L)
                continue;
            // A tank trip (a pour, or a collect, delivery or reclaim of issue #77) counts millibuckets already, every
            // other job counts containers.
            contents.apply(job.key()).ifPresent(held -> result.inbound
                    .computeIfAbsent(job.target(), target -> new HashMap<>())
                    .merge(held.fluid(), job.type().carriesFluid() ? amount : amount * held.millibuckets(), Long::sum));
        }
        return result;
    }

    /**
     * What is left of {@code room}, the millibuckets of {@code fluid} that {@code bay} takes now, once everything on its
     * way there has arrived. An {@code empty} bay has none while another fluid is on its way, because it will hold that
     * one; a bay that already holds {@code fluid} never takes the other, whatever is on its way.
     */
    public long roomFor(L bay, boolean empty, F fluid, long room) {
        Map<F, Long> coming = inbound.get(Objects.requireNonNull(bay, "bay"));
        if (coming == null)
            return Math.max(0L, room);
        for (F other : coming.keySet()) {
            if (empty && !other.equals(fluid))
                return 0L;
        }
        return Math.max(0L, room - coming.getOrDefault(fluid, 0L));
    }
}
