package dev.wareworks.core.production;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The one scheduling rule of a Recipe Selector station (ADR-085, design §5.2): which of the station's open production
 * orders may fetch ingredients now, why the others wait, whose deadline is paused, and when the station's line may
 * switch to another result.
 * <p>
 * <b>One result in the line.</b> A selector station's buffer, Packagers, boxes on the way and machine never hold
 * ingredients of two different results (design I2). The gate keeps that where items enter the line, in the crane's
 * supply needs: only orders of the current {@linkplain StationFacts#selection() selection} are admitted, and the line
 * switches to another result only when no order of any other result has something in the line
 * ({@link #inLine}), the station's buffer is empty, no crane trip is inbound and, in slip mode, the
 * Packagers are idle (design I3). Same-result orders next to each other in creation order run together; a result
 * further back waits its turn (FIFO), and an engaged order of the selection keeps its lane even when an older order
 * becomes the head.
 * <p>
 * <b>Fluid orders</b> (issue #91, ADR-099). A selector-bound fluid order takes part like an item order: its
 * {@linkplain SelectorLineKey line key} is the result the line is set to (content: the fluid's filled bucket), so fluid
 * and item orders queue in one FIFO. A fluid order whose fluid return is missing
 * ({@link StationFacts#fluidReturnFault()}) is skipped while it has nothing in the line, so the item orders behind it
 * run; in the line it keeps the line and fetches nothing. A fluid order whose key is empty can never be selected: it is
 * never the head, and while it is in the line it still keeps the line. An unbound fluid order (created before the
 * selector was switched on, ADR-096 P1a) runs outside the gate: admitted, never a switch target, stopped only by a hold.
 * <p>
 * <b>Deadlines.</b> A queued order ({@link SelectorWait#queues()}) never times out; the head order that is not engaged
 * keeps a running deadline while it waits for something physical, so a broken line still ends visibly; nothing behind
 * the head and no engaged order stopped by a fault runs one (design §9). Under a hold nothing is admitted and nothing
 * runs a deadline.
 * <p>
 * Pure and stateless: the caller evaluates it whenever it needs an answer and performs the switch itself.
 */
public final class SelectorGate {
    private SelectorGate() {}

    /**
     * What the caller knows about one selector station, read without a world scan (design §5.3).
     *
     * @param mode          how the station selects; {@link SelectorMode#NONE} admits every candidate
     * @param selection     the result the station's line is set to, empty before its first switch
     * @param armed         local mode: the selector has confirmed the machine's filter
     * @param fault         a station fault that stops fetching (no selector, no Packager, a filter item, ...); empty for
     *                      none. {@link SelectorWait#MACHINE_BUSY} is special: it stops a switch, not the current lane
     * @param hold          the station is stopped until the player confirms (design §8)
     * @param probeOrder    slip mode: the order that may fetch one run only, until it has brought a result back
     * @param bufferEmpty   the station's buffer (and any tank) is empty
     * @param inboundZero   no crane trip is on its way to the station
     * @param packagersIdle slip mode: no Packager of the station holds or queues a box
     * @param fluidReturnFault why the station's fluid orders cannot fetch (issue #91, R1):
     *                      {@link SelectorWait#NO_FLUID_RETURN}, {@link SelectorWait#FLUID_RETURN_MISSING} or empty
     * @param <K>           item key type
     */
    public record StationFacts<K>(SelectorMode mode, Optional<K> selection, boolean armed,
                                  Optional<SelectorWait> fault, boolean hold, Optional<UUID> probeOrder,
                                  boolean bufferEmpty, boolean inboundZero, boolean packagersIdle,
                                  Optional<SelectorWait> fluidReturnFault) {
        public StationFacts {
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(selection, "selection");
            Objects.requireNonNull(fault, "fault");
            Objects.requireNonNull(probeOrder, "probeOrder");
            Objects.requireNonNull(fluidReturnFault, "fluidReturnFault");
            fault = fault.filter(wait -> wait != SelectorWait.NONE);
            fluidReturnFault.ifPresent(wait -> {
                if (wait != SelectorWait.NO_FLUID_RETURN && wait != SelectorWait.FLUID_RETURN_MISSING)
                    throw new IllegalArgumentException("not a fluid return fault: " + wait);
            });
        }

        /** The facts of a station whose fluid return is fine (or that makes no fluid). */
        public StationFacts(SelectorMode mode, Optional<K> selection, boolean armed, Optional<SelectorWait> fault,
                boolean hold, Optional<UUID> probeOrder, boolean bufferEmpty, boolean inboundZero,
                boolean packagersIdle) {
            this(mode, selection, armed, fault, hold, probeOrder, bufferEmpty, inboundZero, packagersIdle,
                    Optional.empty());
        }
    }

    /**
     * The gate's answer for one station.
     *
     * @param admitted    the orders whose supply lines may fetch now
     * @param waits       why each other candidate waits ({@link SelectorWait#PROBE_ONE_RUN} also names an admitted
     *                    order that is capped)
     * @param runCaps     admitted orders that may fetch only this many runs' worth of each line (the probe: 1)
     * @param paused      the orders whose deadline must not run ({@code ProductionOrders#timeOut} also-blocked set)
     * @param switchTo    the result the caller should switch the station's line to now, if any
     * @param firstResult the result the station is working on or about to: the selection while it runs, else the
     *                    head's result (for the wait text)
     * @param <K>         item key type
     */
    public record Decision<K>(Set<UUID> admitted, Map<UUID, SelectorWait> waits, Map<UUID, Integer> runCaps,
                              Set<UUID> paused, Optional<K> switchTo, Optional<K> firstResult) {
        public Decision {
            admitted = Collections.unmodifiableSet(new LinkedHashSet<>(admitted));
            waits = Collections.unmodifiableMap(new LinkedHashMap<>(waits));
            runCaps = Collections.unmodifiableMap(new LinkedHashMap<>(runCaps));
            paused = Collections.unmodifiableSet(new LinkedHashSet<>(paused));
            Objects.requireNonNull(switchTo, "switchTo");
            Objects.requireNonNull(firstResult, "firstResult");
        }

        /** No candidate: nothing admitted, nothing waits, nothing switches. */
        public static <K> Decision<K> empty() {
            return new Decision<>(Set.of(), Map.of(), Map.of(), Set.of(), Optional.empty(), Optional.empty());
        }

        /** Why {@code orderId} waits, {@link SelectorWait#NONE} for an admitted order or one the gate did not see. */
        public SelectorWait waitOf(UUID orderId) {
            return waits.getOrDefault(orderId, SelectorWait.NONE);
        }
    }

    /**
     * Decides for one station.
     *
     * @param openAtStation the station's open orders in creation order (finished ones are ignored)
     * @param chainBlocked  whether an order waits for a step of its own plan; such an order fetches nothing anyway
     *                      (ADR-032) and is no candidate, but still counts when it is engaged
     * @param facts         what the caller knows about the station
     * @param key           the result the line must be set to for an order (issue #91)
     */
    public static <K, L> Decision<K> decide(List<ProductionOrder<K, L>> openAtStation, Predicate<UUID> chainBlocked,
            StationFacts<K> facts, SelectorLineKey<K, L> key) {
        Objects.requireNonNull(openAtStation, "openAtStation");
        Objects.requireNonNull(chainBlocked, "chainBlocked");
        Objects.requireNonNull(facts, "facts");
        Objects.requireNonNull(key, "key");
        List<ProductionOrder<K, L>> open = new ArrayList<>(openAtStation.size());
        for (ProductionOrder<K, L> order : openAtStation) {
            if (order != null && order.isOpen())
                open.add(order);
        }
        List<ProductionOrder<K, L>> all = new ArrayList<>(open.size());
        for (ProductionOrder<K, L> order : open) {
            if (!chainBlocked.test(order.id()))
                all.add(order);
        }
        if (all.isEmpty())
            return Decision.empty();
        // An unbound fluid order (issue #82, ADR-096 P1a, kept by issue #91 R7) was created before the selector was
        // switched on. It never takes part in a switch and only a hold stops it; while it has something in the line it
        // still keeps the line from switching to another result ({@link #engagedOther}). A bound fluid order is a
        // candidate like an item order (issue #91).
        List<ProductionOrder<K, L>> candidates = new ArrayList<>(all.size());
        List<UUID> outside = new ArrayList<>();
        for (ProductionOrder<K, L> order : all) {
            if (order.makesFluid() && !order.selectorBound())
                outside.add(order.id());
            else
                candidates.add(order);
        }
        Optional<K> selection = facts.selection();
        Optional<K> headResult = candidates.isEmpty() ? Optional.empty() : key.keyOf(candidates.getFirst());
        Set<UUID> admitted = new LinkedHashSet<>();
        Map<UUID, SelectorWait> waits = new LinkedHashMap<>();
        Map<UUID, Integer> runCaps = new LinkedHashMap<>();
        Set<UUID> paused = new LinkedHashSet<>();

        if (!facts.mode().selects()) {
            for (ProductionOrder<K, L> order : all)
                admitted.add(order.id());
            return new Decision<>(admitted, waits, runCaps, paused, Optional.empty(), headResult);
        }

        // A hold stops the whole station (design I5, §8): nothing fetches, nothing switches, no deadline runs.
        if (facts.hold()) {
            for (ProductionOrder<K, L> order : all) {
                waits.put(order.id(), SelectorWait.HOLD);
                paused.add(order.id());
            }
            return new Decision<>(admitted, waits, runCaps, paused, Optional.empty(), selection.or(() -> headResult));
        }

        // Fluid orders that cannot be the head (issue #91): one whose fluid the line cannot be set to (R6) never is, in
        // the line or not; while it is in the line it still keeps it ({@link #engagedOther}). One whose fluid return is
        // missing is skipped while it has nothing in the line (R1), so the orders behind it run; in the line it stays a
        // candidate, keeps the line and fetches nothing (step 3). An order of any kind with an empty key is treated the
        // same way, so no key is ever unwrapped below.
        Optional<SelectorWait> fluidFault = facts.fluidReturnFault();
        for (var it = candidates.iterator(); it.hasNext(); ) {
            ProductionOrder<K, L> order = it.next();
            SelectorWait skipped = null;
            if (key.keyOf(order).isEmpty())
                skipped = SelectorWait.FLUID_NO_BUCKET;
            else if (order.makesFluid() && fluidFault.isPresent() && !inLine(order, selection, key))
                skipped = fluidFault.get();
            if (skipped != null) {
                it.remove();
                waits.put(order.id(), skipped);
                paused.add(order.id());
            }
        }

        admitted.addAll(outside);
        if (candidates.isEmpty())
            return new Decision<>(admitted, waits, runCaps, paused, Optional.empty(), selection);
        ProductionOrder<K, L> head = candidates.getFirst();

        Optional<SelectorWait> fault = facts.fault();
        if (facts.mode() == SelectorMode.LOCAL && !facts.armed() && fault.isEmpty())
            fault = Optional.of(SelectorWait.ARMING);

        // 0. Defensive (review fix): no selection although an order has handed something over. The line already holds
        //    that order's ingredients, so the selection goes back to its result at once, without the drain checks a
        //    real switch needs. FIFO alone would leave the engaged order BEHIND an older head of another result, which
        //    waits LINE_BUSY for it, and nothing would ever move again or time out.
        if (selection.isEmpty()) {
            Optional<K> inLine = oldestEngagedResult(open, key);
            if (inLine.isPresent()) {
                Optional<SelectorWait> otherFault = fault
                        .filter(wait -> wait != SelectorWait.MACHINE_BUSY && wait != SelectorWait.ARMING);
                SelectorWait restoring = otherFault.orElse(fault.filter(SelectorWait.MACHINE_BUSY::equals).isPresent()
                        ? SelectorWait.MACHINE_BUSY : SelectorWait.SWITCHING);
                for (ProductionOrder<K, L> order : candidates) {
                    waits.put(order.id(), key.keyOf(order).equals(inLine) ? restoring : SelectorWait.BEHIND);
                    paused.add(order.id());
                }
                return new Decision<>(admitted, waits, runCaps, paused, inLine, inLine);
            }
        }

        // 1. The orders that may run on the current selection.
        List<ProductionOrder<K, L>> runSet = new ArrayList<>();
        if (selection.isPresent()) {
            K selected = selection.get();
            boolean prefix = true;
            for (ProductionOrder<K, L> order : candidates) {
                boolean same = key.keyOf(order).equals(Optional.of(selected));
                prefix &= same;
                // Sticky: an engaged order of the selection finishes its lane; FIFO: same-result neighbours of the head
                // run together.
                if (same && (inLine(order, selection, key) || prefix))
                    runSet.add(order);
            }
            // Never start a newcomer while another result is in the line.
            if (engagedOther(open, selected, selection, key))
                runSet.removeIf(order -> !inLine(order, selection, key));
        }

        // 2. A switch to the head's result (never empty: empty keys left the candidates above).
        Optional<K> headKey = key.keyOf(head);
        boolean switchDue = !selection.equals(headKey) && !runSet.contains(head);
        Optional<K> switchTo = Optional.empty();
        SelectorWait headWait = SelectorWait.BEHIND;
        if (switchDue) {
            Optional<SelectorWait> otherFault = fault
                    .filter(wait -> wait != SelectorWait.MACHINE_BUSY && wait != SelectorWait.ARMING);
            if (engagedOther(open, headKey.orElseThrow(), selection, key)) {
                headWait = SelectorWait.LINE_BUSY;
            } else if (!facts.bufferEmpty()) {
                headWait = SelectorWait.BUFFER_NOT_EMPTY;
            } else if (!facts.inboundZero()) {
                headWait = SelectorWait.CRANE_INBOUND;
            } else if (facts.mode() == SelectorMode.SLIPS && !facts.packagersIdle()) {
                headWait = SelectorWait.PACKAGER_BUSY;
            } else if (otherFault.isPresent()) {
                headWait = otherFault.get();
            } else {
                // The caller performs the switch (design §6.1, §7.4); a busy machine keeps it pending and retried.
                switchTo = headKey;
                headWait = fault.filter(SelectorWait.MACHINE_BUSY::equals).isPresent() ? SelectorWait.MACHINE_BUSY
                        : SelectorWait.SWITCHING;
            }
        }

        // 3. Admission of the run set.
        Optional<UUID> probe = facts.probeOrder().filter(id -> probeOpen(open, id));
        Optional<SelectorWait> stopping = fault.filter(wait -> wait != SelectorWait.MACHINE_BUSY);
        for (ProductionOrder<K, L> order : runSet) {
            if (stopping.isPresent()) {
                waits.put(order.id(), stopping.get());
            } else if (order.makesFluid() && fluidFault.isPresent()) {
                // In the line with its fluid return missing (R1): it keeps the line and fetches nothing.
                waits.put(order.id(), fluidFault.get());
            } else if (probe.isPresent() && !probe.get().equals(order.id())
                    && !inLine(order, selection, key)) {
                waits.put(order.id(), SelectorWait.PROBE_BEHIND);
            } else {
                admitted.add(order.id());
                if (probe.isPresent() && probe.get().equals(order.id())) {
                    runCaps.put(order.id(), 1);
                    waits.put(order.id(), SelectorWait.PROBE_ONE_RUN);
                }
            }
        }

        // 4. Everybody else.
        for (ProductionOrder<K, L> order : candidates) {
            if (runSet.contains(order))
                continue;
            waits.put(order.id(), order == head && switchDue ? headWait : SelectorWait.BEHIND);
        }

        // 5. Deadlines: only the head may run its clock while it waits for something physical; queues never time out;
        //    an engaged order stopped by a fault waits for the player.
        for (ProductionOrder<K, L> order : candidates) {
            SelectorWait wait = waits.get(order.id());
            if (wait == null || admitted.contains(order.id()))
                continue;
            if (wait.queues() || order != head || inLine(order, selection, key))
                paused.add(order.id());
        }
        Optional<K> firstResult = runSet.isEmpty() ? headKey : selection;
        return new Decision<>(admitted, waits, runCaps, paused, switchTo, firstResult);
    }

    /**
     * Whether {@code order} has ingredients in the station's line (issues #72, #74): a trip handed something over, or the
     * line is set to its result and it is {@linkplain ProductionOrder#engaged() engaged} by fluid that already stood in
     * the station's tank. While the line is set to another result such fluid holds nothing: the order has not had its
     * turn, and letting it hold the line would stop the head for an order that itself waits behind the head.
     * <p>
     * The one rule for "in the line": the gate, a cancel (trim or end), a failing plan, the binding of a return input
     * and the products a return input expects all ask it. "Set to its result" compares the selection with the order's
     * {@linkplain SelectorLineKey line key} (issue #91, R2): a fluid order engaged by fluid standing in the tank is in
     * the line only while the station is set to its fluid's bucket.
     */
    public static <K, L> boolean inLine(ProductionOrder<K, L> order, Optional<K> selection,
            SelectorLineKey<K, L> key) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(key, "key");
        return order.handedOver() || order.engaged() && selection.isPresent()
                && selection.equals(key.keyOf(order));
    }

    /**
     * Whether any open order of the station, chain-blocked and trimmed ones included, has something in the line for a
     * result other than {@code result}. An order whose key is empty counts as another result.
     */
    private static <K, L> boolean engagedOther(List<ProductionOrder<K, L>> open, K result, Optional<K> selection,
            SelectorLineKey<K, L> key) {
        for (ProductionOrder<K, L> order : open) {
            if (inLine(order, selection, key) && !key.keyOf(order).equals(Optional.of(result)))
                return true;
        }
        return false;
    }

    /**
     * The key of the oldest open item or selector-bound fluid order of the station that has handed something over, if
     * any; an unbound fluid order never restores the line (R7), and an empty key is skipped.
     */
    private static <K, L> Optional<K> oldestEngagedResult(List<ProductionOrder<K, L>> open,
            SelectorLineKey<K, L> key) {
        for (ProductionOrder<K, L> order : open) {
            if (!order.handedOver() || order.makesFluid() && !order.selectorBound())
                continue;
            Optional<K> result = key.keyOf(order);
            if (result.isPresent())
                return result;
        }
        return Optional.empty();
    }

    /** Whether the probe order {@code id} is open at the station and has not brought a result back yet. */
    private static <K, L> boolean probeOpen(List<ProductionOrder<K, L>> open, UUID id) {
        for (ProductionOrder<K, L> order : open) {
            if (order.id().equals(id))
                return order.produced() == 0L;
        }
        return false;
    }
}
