package dev.wareworks.content.controller;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;

/**
 * What the open <b>tank lines</b> of a warehouse and the cranes' pour trips have promised (issue #70, ADR-093), in
 * millibuckets: the pour route's sibling of {@link FillLedger}. Never saved: rebuilt per question from the open orders
 * and the jobs the dispatch tracks, so it costs O(jobs + tank lines).
 * <p>
 * A pour trip goes through two stages, and the ledger answers for each of them:
 * <ul>
 * <li><b>planned</b> (not pumped yet): its millibuckets are still in the bay and promised to the trip —
 * {@link #reservedAtBay}, which a second trip or a bucket fill must not be offered;</li>
 * <li><b>held</b> (pumped, not all poured): its millibuckets are in the crane's tank, so the line no longer owes them
 * to the bays ({@link #owedFluid}).</li>
 * </ul>
 * In both stages the trip is <b>inbound</b> to its station ({@link #inboundAt}, {@link #inboundFluids}): the room of the
 * station's compartment and the claim on an empty compartment are taken before the crane arrives, so a crane never
 * arrives with a third fluid.
 * <p>
 * Pure Java over generic keys, so it is unit tested without a world.
 *
 * @param <K> item key type (a tank line's key, the fluid's filled bucket)
 * @param <F> fluid key type
 * @param <L> location type
 */
public final class PourLedger<K, F, L> {
    /**
     * One open tank line as the ledger sees it.
     *
     * @param id          the line, which its pour trips carry as their request id
     * @param key         the line's key
     * @param fluid       the line's fluid
     * @param station     the production station of its order
     * @param remainingMb what the line still needs, in millibuckets
     * @param <K>         item key type
     * @param <F>         fluid key type
     * @param <L>         location type
     */
    public record Line<K, F, L>(UUID id, K key, F fluid, L station, int remainingMb) {
        public Line {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(fluid, "fluid");
            Objects.requireNonNull(station, "station");
            remainingMb = Math.max(0, remainingMb);
        }
    }

    /** Where a station's inbound pours are counted: one fluid at one station. */
    private record Inbound<F, L>(L station, F fluid) {
    }

    private final Map<L, Long> reservedAtBay = new HashMap<>();
    private final Map<Inbound<F, L>, Long> inbound = new HashMap<>();
    private final Map<L, Set<F>> inboundFluids = new HashMap<>();
    private final Map<UUID, Long> inFlight = new HashMap<>();
    private final Map<F, Long> owedFluid = new HashMap<>();
    private final Map<UUID, Long> held = new HashMap<>();
    private final Map<UUID, Long> owedBy = new HashMap<>();

    private PourLedger() {
    }

    /**
     * The ledger of {@code lines} and the jobs the cranes carry.
     *
     * @param lines the open tank lines of the warehouse
     * @param jobs  the jobs the dispatch tracks; only {@code POUR} and {@code TANK_DELIVER} jobs that serve one of
     *              {@code lines} count, except that a {@code TANK_DELIVER} that has not pumped yet keeps its bay fluid
     *              reserved even while its line is missing (its fluid output's chunk is unloaded, issue #77)
     */
    public static <K, F, L> PourLedger<K, F, L> of(Collection<Line<K, F, L>> lines,
            Collection<? extends TransportJob<K, L>> jobs) {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(jobs, "jobs");
        PourLedger<K, F, L> ledger = new PourLedger<>();
        Map<UUID, Line<K, F, L>> byId = new HashMap<>();
        for (Line<K, F, L> line : lines) {
            if (line != null)
                byId.put(line.id(), line);
        }
        Map<UUID, Long> held = ledger.held;
        for (TransportJob<K, L> job : jobs) {
            if (job == null || job.requestId().isEmpty()
                    || job.type() != JobType.POUR && job.type() != JobType.TANK_DELIVER)
                continue;
            Line<K, F, L> line = byId.get(job.requestId().get());
            if (line == null) {
                // A delivery to a fluid output whose chunk is unloaded has no line this run (issue #77), but the bay
                // fluid it will pump stays promised: without this, another trip could be planned on the same fluid.
                if (job.type() == JobType.TANK_DELIVER && !job.picked())
                    ledger.reservedAtBay.merge(job.source(), (long) job.plannedAmount(), Long::sum);
                continue;
            }
            long carried = job.picked() ? job.heldAmount() : job.plannedAmount();
            if (!job.picked())
                ledger.reservedAtBay.merge(job.source(), (long) job.plannedAmount(), Long::sum);
            // A pour rerouted back into a bay goes to no station any more: what it holds is no part of the line, so it
            // neither lowers what the line owes the bays nor counts as on its way.
            if (carried <= 0 || !job.target().equals(line.station()))
                continue;
            if (job.picked())
                held.merge(line.id(), carried, Long::sum);
            ledger.inFlight.merge(line.id(), carried, Long::sum);
            ledger.inbound.merge(new Inbound<>(line.station(), line.fluid()), carried, Long::sum);
            ledger.inboundFluids.computeIfAbsent(line.station(), station -> new HashSet<>()).add(line.fluid());
        }
        for (Line<K, F, L> line : byId.values()) {
            long owed = Math.max(0L, line.remainingMb() - held.getOrDefault(line.id(), 0L));
            if (owed > 0) {
                ledger.owedFluid.merge(line.fluid(), owed, Long::sum);
                ledger.owedBy.merge(line.id(), owed, Long::sum);
            }
        }
        return ledger;
    }

    /** Millibuckets the pour trips that have not pumped yet will take out of {@code bay}. */
    public long reservedAtBay(L bay) {
        return reservedAtBay.getOrDefault(Objects.requireNonNull(bay, "bay"), 0L);
    }

    /** Millibuckets of {@code fluid} on their way to {@code station}: planned and held in a crane's tank. */
    public long inboundAt(L station, F fluid) {
        return inbound.getOrDefault(new Inbound<>(Objects.requireNonNull(station, "station"),
                Objects.requireNonNull(fluid, "fluid")), 0L);
    }

    /** The fluids with a planned or held pour on its way to {@code station} (unmodifiable). */
    public Set<F> inboundFluids(L station) {
        Set<F> fluids = inboundFluids.get(Objects.requireNonNull(station, "station"));
        return fluids == null ? Set.of() : Set.copyOf(fluids);
    }

    /** Millibuckets on their way to the station for tank line {@code line}: planned, or in a crane's tank. */
    public long inFlight(UUID line) {
        return inFlight.getOrDefault(Objects.requireNonNull(line, "line"), 0L);
    }

    /**
     * Millibuckets the cranes' tanks hold for line {@code line} on their way to its station: pumped, not poured yet
     * (issue #77). Part of {@link #inFlight}; it has left the bays, so the fluid index no longer counts it.
     */
    public long heldFor(UUID line) {
        return held.getOrDefault(Objects.requireNonNull(line, "line"), 0L);
    }

    /** Millibuckets line {@code line} alone still needs out of the bays: its share of {@link #owedFluid}. */
    public long owedBy(UUID line) {
        return owedBy.getOrDefault(Objects.requireNonNull(line, "line"), 0L);
    }

    /**
     * Millibuckets of {@code fluid} the open tank lines still need <b>out of the bays</b>: each line's remainder less
     * what the cranes' tanks already hold for it, never negative.
     */
    public long owedFluid(F fluid) {
        return owedFluid.getOrDefault(Objects.requireNonNull(fluid, "fluid"), 0L);
    }

    /** Whether nothing at all is promised. */
    public boolean isEmpty() {
        return reservedAtBay.isEmpty() && inbound.isEmpty() && owedFluid.isEmpty();
    }
}
